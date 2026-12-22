package com.famcura.service.summary;

import com.famcura.dto.summary.AiSummaryDtos.AskRecordsRequest;
import com.famcura.dto.summary.AiSummaryDtos.AskRecordsResponse;
import com.famcura.dto.summary.AiSummaryDtos.ComparisonItem;
import com.famcura.dto.summary.AiSummaryDtos.ExplainedFinding;
import com.famcura.dto.summary.AiSummaryDtos.FreshnessStatus;
import com.famcura.dto.summary.AiSummaryDtos.GenerateSummaryRequest;
import com.famcura.dto.summary.AiSummaryDtos.HealthSummaryListItem;
import com.famcura.dto.summary.AiSummaryDtos.HealthSummaryResponse;
import com.famcura.dto.summary.AiSummaryDtos.InsightItem;
import com.famcura.dto.summary.AiSummaryDtos.MemberOption;
import com.famcura.dto.summary.AiSummaryDtos.MissingInfoItem;
import com.famcura.dto.summary.AiSummaryDtos.SourceReference;
import com.famcura.dto.summary.AiSummaryDtos.SummaryContextResponse;
import com.famcura.dto.summary.AiSummaryDtos.ValidationReport;
import com.famcura.dto.vault.LabComparisonSeries;
import com.famcura.entity.DoseStatus;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.HealthSummary;
import com.famcura.entity.MedicalDocument;
import com.famcura.entity.Medication;
import com.famcura.entity.MedicationDose;
import com.famcura.entity.MedicationInventory;
import com.famcura.entity.MedicationStatus;
import com.famcura.entity.SummaryType;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.HealthSummaryRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.MedicationDoseRepository;
import com.famcura.repository.MedicationInventoryRepository;
import com.famcura.repository.MedicationRepository;
import com.famcura.repository.UserRepository;
import com.famcura.service.vault.MedicalVaultService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Contextual AI Health Summary & Source-Traceable Q&A Engine.
 *
 * Connects:
 * - Family member health profiles (including allergy notes)
 * - Medical Vault documents (verified & AI-draft extracted findings, reports, dates)
 * - Compatible unit-safe laboratory comparisons (via {@link MedicalVaultService#getLabComparisons})
 * - Active & historical medications + 30-day dose adherence + stock/expiry alerts
 * - Saved historical summaries (continuous staleness/freshness detection)
 *
 * Never invents missing facts, never diagnoses/prescribes/changes doses, and
 * validates every summary through {@link SummaryQualityValidator} before display.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiSummaryService {

    public static final String SUMMARY_DISCLAIMER =
            "This summary organizes information from your uploaded FamCura records for educational review only. "
                    + "It is NOT a medical diagnosis, prescription, or substitute for a qualified healthcare professional. "
                    + "Always confirm findings and medication questions with your doctor or pharmacist.";

    private static final String DIAGNOSIS_REFUSAL =
            "I can help explain your recorded medical information, but a medical diagnosis requires evaluation by a qualified healthcare professional.";
    private static final String MED_CHANGE_REFUSAL =
            "I cannot prescribe medications, change dosages, or recommend starting or stopping any treatment. Please discuss medication changes with your doctor or pharmacist.";
    private static final String MISSING_ALLERGY_MSG =
            "I couldn't find any allergy information in your available records. This does not necessarily mean you have no allergies.";

    private static final Map<String, String> TERM_GLOSSARY = buildGlossary();

    private final UserRepository userRepository;
    private final FamilyMemberRepository familyMemberRepository;
    private final MedicalDocumentRepository documentRepository;
    private final MedicationRepository medicationRepository;
    private final MedicationDoseRepository doseRepository;
    private final MedicationInventoryRepository inventoryRepository;
    private final HealthSummaryRepository summaryRepository;
    private final MedicalVaultService medicalVaultService;
    private final SummaryQualityValidator validator;
    private final GeminiSummaryEnhancerService geminiEnhancer;
    private final JsonMapper jsonMapper;

    @Transactional(readOnly = true)
    public SummaryContextResponse getContext(Long userId, String rawScope) {
        String scope = normalizeScope(rawScope);
        ScopedContext ctx = loadScopedContext(userId, scope);
        FreshnessStatus freshness = computeFreshness(userId, scope, ctx);

        List<MemberOption> options = buildMemberOptions(userId);
        return new SummaryContextResponse(
                scope,
                ctx.patientLabel,
                ctx.documents.size(),
                ctx.verifiedDocCount,
                ctx.aiDraftDocCount,
                ctx.activeMeds.size(),
                ctx.historicalMeds.size(),
                ctx.outcomeDoseCount30d,
                ctx.adherencePercent30d,
                !ctx.allergyNotes.isEmpty(),
                geminiEnhancer.isConfigured(),
                freshness,
                options
        );
    }

    @Transactional
    public HealthSummaryResponse generateSummary(Long userId, GenerateSummaryRequest request) {
        String scope = normalizeScope(request.familyMemberScope());
        SummaryType type = request.summaryType();
        ScopedContext ctx = loadScopedContext(userId, scope);
        Instant now = Instant.now();
        LocalDate today = LocalDate.now();

        List<SourceReference> allSources = new ArrayList<>();
        Set<String> validSourceKeys = new HashSet<>();
        registerSources(ctx, allSources, validSourceKeys);

        List<ExplainedFinding> explainedFindings = extractExplainedFindings(ctx);
        List<ComparisonItem> comparisons = buildCompatibleComparisons(userId, scope, ctx);
        List<MissingInfoItem> missingInfo = identifyMissingInfo(ctx);
        List<String> correlations = buildCorrelations(ctx, comparisons, explainedFindings);
        List<InsightItem> insights = buildInsights(type, ctx, explainedFindings, comparisons, missingInfo);
        Set<String> doctorQuestions = new LinkedHashSet<>(buildDoctorQuestions(ctx, explainedFindings, comparisons, missingInfo));

        // Deterministic, grounded executive summary (never faked AI)
        String executiveSummary = buildDeterministicExecutiveSummary(type, ctx, explainedFindings, comparisons, missingInfo);
        String generationMode = "EVIDENCE_SYNTHESIS";
        String modelUsed = null;

        // Layer optional Gemini synthesis strictly over retrieved evidence when configured
        if (geminiEnhancer.isConfigured() && (!ctx.documents.isEmpty() || !ctx.allMeds.isEmpty())) {
            String evidenceJson = buildGroundedEvidenceJson(ctx, explainedFindings, comparisons, missingInfo);
            GeminiSummaryEnhancerService.EnhancedSummaryResult enhanced =
                    geminiEnhancer.enhanceSummary(type.getLabel(), ctx.patientLabel, evidenceJson);
            if (enhanced != null && StringUtils.hasText(enhanced.executiveSummary())
                    && !validator.containsUnsafeAdvice(enhanced.executiveSummary())) {
                executiveSummary = enhanced.executiveSummary();
                generationMode = "GEMINI_ENHANCED";
                modelUsed = enhanced.modelUsed();
                enhanced.additionalCorrelations().stream()
                        .filter(c -> !validator.containsUnsafeAdvice(c))
                        .limit(5)
                        .forEach(correlations::add);
                enhanced.questionsForDoctor().stream()
                        .filter(q -> !validator.containsUnsafeAdvice(q))
                        .limit(6)
                        .forEach(doctorQuestions::add);
            }
        }

        // Validate against 8-point safety & integrity rules before persisting/displaying
        ValidationReport validation = validator.validate(
                executiveSummary,
                insights,
                explainedFindings,
                comparisons,
                missingInfo,
                validSourceKeys,
                today
        );

        String title = type.getLabel() + " — " + ctx.patientLabel;
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("insights", insights);
        payload.put("correlations", correlations);
        payload.put("explainedFindings", explainedFindings);
        payload.put("comparisons", comparisons);
        payload.put("missingInformation", missingInfo);
        payload.put("questionsForDoctor", new ArrayList<>(doctorQuestions));
        payload.put("allSources", allSources);
        payload.put("validation", validation);

        List<Long> docIds = ctx.documents.stream().map(MedicalDocument::getId).toList();
        List<Long> medIds = ctx.allMeds.stream().map(Medication::getId).toList();

        HealthSummary saved = summaryRepository.save(HealthSummary.builder()
                .user(user)
                .familyMember(ctx.familyMember)
                .familyMemberScope(scope)
                .patientLabel(ctx.patientLabel)
                .summaryType(type)
                .title(title)
                .executiveSummary(executiveSummary)
                .payloadJson(writeJson(payload))
                .generationMode(generationMode)
                .modelUsed(modelUsed)
                .documentCount(ctx.documents.size())
                .medicationCount(ctx.allMeds.size())
                .doseOutcomeCount(ctx.outcomeDoseCount30d)
                .includedDocIdsJson(writeJson(docIds))
                .includedMedIdsJson(writeJson(medIds))
                .sourceWatermarkUtc(now)
                .validationPassed(validation.passed())
                .validationNotesJson(writeJson(validation.warnings()))
                .build());

        FreshnessStatus freshNow = new FreshnessStatus(
                true, true, saved.getCreatedAt(), 0, 0, 0, List.of(),
                "Up to date — reflects all currently available records."
        );

        return new HealthSummaryResponse(
                saved.getId(),
                scope,
                ctx.patientLabel,
                type,
                type.getLabel(),
                title,
                executiveSummary,
                generationMode,
                modelUsed,
                saved.getCreatedAt(),
                saved.getDocumentCount(),
                saved.getMedicationCount(),
                saved.getDoseOutcomeCount(),
                freshNow,
                validation,
                insights,
                correlations,
                explainedFindings,
                comparisons,
                missingInfo,
                new ArrayList<>(doctorQuestions),
                allSources,
                SUMMARY_DISCLAIMER
        );
    }

    @Transactional(readOnly = true)
    public List<HealthSummaryListItem> listHistory(Long userId, String rawScope) {
        String scope = normalizeScope(rawScope);
        List<HealthSummary> items = "ALL".equals(scope)
                ? summaryRepository.findTop30ByUserIdOrderByCreatedAtDesc(userId)
                : summaryRepository.findTop30ByUserIdAndFamilyMemberScopeOrderByCreatedAtDesc(userId, scope);

        ScopedContext currentCtx = loadScopedContext(userId, scope);
        return items.stream().map(s -> {
            FreshnessStatus f = computeFreshnessAgainst(s, currentCtx);
            return new HealthSummaryListItem(
                    s.getId(),
                    s.getFamilyMemberScope(),
                    s.getPatientLabel(),
                    s.getSummaryType(),
                    s.getSummaryType().getLabel(),
                    s.getTitle(),
                    s.getGenerationMode(),
                    s.getCreatedAt(),
                    s.getDocumentCount(),
                    s.getMedicationCount(),
                    s.isValidationPassed(),
                    !f.upToDate()
            );
        }).toList();
    }

    @Transactional(readOnly = true)
    public HealthSummaryResponse getById(Long userId, Long summaryId) {
        HealthSummary s = summaryRepository.findByIdAndUserId(summaryId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Summary not found"));
        ScopedContext ctx = loadScopedContext(userId, s.getFamilyMemberScope());
        FreshnessStatus freshness = computeFreshnessAgainst(s, ctx);

        try {
            JsonNode root = jsonMapper.readTree(s.getPayloadJson());
            return new HealthSummaryResponse(
                    s.getId(),
                    s.getFamilyMemberScope(),
                    s.getPatientLabel(),
                    s.getSummaryType(),
                    s.getSummaryType().getLabel(),
                    s.getTitle(),
                    s.getExecutiveSummary(),
                    s.getGenerationMode(),
                    s.getModelUsed(),
                    s.getCreatedAt(),
                    s.getDocumentCount(),
                    s.getMedicationCount(),
                    s.getDoseOutcomeCount(),
                    freshness,
                    jsonMapper.treeToValue(root.path("validation"), ValidationReport.class),
                    readList(root.path("insights"), InsightItem.class),
                    readStrings(root.path("correlations")),
                    readList(root.path("explainedFindings"), ExplainedFinding.class),
                    readList(root.path("comparisons"), ComparisonItem.class),
                    readList(root.path("missingInformation"), MissingInfoItem.class),
                    readStrings(root.path("questionsForDoctor")),
                    readList(root.path("allSources"), SourceReference.class),
                    SUMMARY_DISCLAIMER
            );
        } catch (Exception ex) {
            throw new BadRequestException("Could not parse saved summary record");
        }
    }

    @Transactional(readOnly = true)
    public AskRecordsResponse askRecords(Long userId, AskRecordsRequest request) {
        String scope = normalizeScope(request.familyMemberScope());
        String question = request.question().trim();
        String qLower = question.toLowerCase(Locale.ROOT);
        ScopedContext ctx = loadScopedContext(userId, scope);
        LocalDate today = LocalDate.now();

        // 1. Strict safety refusals FIRST (never allow Gemini or heuristics to violate safety)
        boolean isAllergyOrRecordQuery = qLower.contains("allerg") || qLower.contains("recorded") || qLower.contains("in my profile") || qLower.contains("missing");
        if (qLower.matches(".*\\b(diagnos\\w*|what disease|is it cancer|confirm if i have)\\b.*")
                || (!isAllergyOrRecordQuery && qLower.matches(".*\\bdo i have\\b.*"))) {
            return new AskRecordsResponse(
                    question, "DIAGNOSIS_REQUEST", DIAGNOSIS_REFUSAL,
                    "No medical diagnosis can be produced from uploaded records alone.",
                    "A clinician considers physical exams, complete history, and validated testing together.",
                    true, true, "SAFETY_GUARDRAIL", null, List.of(),
                    List.of("FamCura AI cannot diagnose medical conditions."),
                    List.of("What should I discuss with my doctor?", "Summarize my latest medical report."),
                    SUMMARY_DISCLAIMER, today
            );
        }
        if (qLower.matches(".*\\b(prescribe|should i stop|stop taking|change my dose|increase dose|decrease dose|what medicine should i take)\\b.*")) {
            return new AskRecordsResponse(
                    question, "MEDICATION_CHANGE_REQUEST", MED_CHANGE_REFUSAL,
                    "Recorded medications are shown for reference only.",
                    "Medication decisions require a licensed doctor or pharmacist.",
                    true, true, "SAFETY_GUARDRAIL", null, medSources(ctx.activeMeds),
                    List.of("FamCura AI cannot prescribe or alter medication plans."),
                    List.of("Which medications are currently recorded?", "What should I discuss with my doctor?"),
                    SUMMARY_DISCLAIMER, today
            );
        }

        // 2. Grounded retrieval across real records
        List<ExplainedFinding> findings = extractExplainedFindings(ctx);
        List<ComparisonItem> comparisons = buildCompatibleComparisons(userId, scope, ctx);
        List<MissingInfoItem> missingInfo = identifyMissingInfo(ctx);

        // Allergy intent with exact honest uncertainty message
        if (qLower.contains("allerg")) {
            if (ctx.allergyNotes.isEmpty()) {
                return new AskRecordsResponse(
                        question, "ALLERGY_QUERY", MISSING_ALLERGY_MSG,
                        "0 allergy entries found across available family profiles and documents.",
                        "An empty allergy field is missing documentation — not confirmation of safety.",
                        true, false, "EVIDENCE_RETRIEVAL", null, List.of(),
                        List.of("Add verified allergy details in Family Members or upload an allergy record in Medical Vault."),
                        List.of("Which medical information is missing from my profile?"),
                        SUMMARY_DISCLAIMER, today
                );
            }
            return new AskRecordsResponse(
                    question, "ALLERGY_QUERY",
                    "The following allergy notes were found in your records: " + String.join(" | ", ctx.allergyNotes),
                    ctx.allergyNotes.size() + " profile/document note(s) reference allergies.",
                    "Always verify allergy history directly with your doctor or pharmacist before starting any treatment.",
                    false, false, "EVIDENCE_RETRIEVAL", null, ctx.allergySources,
                    List.of("Profile notes may be incomplete and do not constitute automated allergy clearance."),
                    List.of("Which medications are currently recorded?"),
                    SUMMARY_DISCLAIMER, today
            );
        }

        // Optional Gemini grounded answer (never replaces safety checks!)
        if (geminiEnhancer.isConfigured() && (!ctx.documents.isEmpty() || !ctx.allMeds.isEmpty())) {
            String evidence = buildGroundedEvidenceJson(ctx, findings, comparisons, missingInfo);
            GeminiSummaryEnhancerService.EnhancedAnswerResult enhanced =
                    geminiEnhancer.answerGroundedQuestion(question, ctx.patientLabel, evidence);
            if (enhanced != null && StringUtils.hasText(enhanced.answer())
                    && !validator.containsUnsafeAdvice(enhanced.answer())) {
                List<SourceReference> cited = selectRelevantSources(qLower, ctx, findings);
                return new AskRecordsResponse(
                        question, detectIntent(qLower), enhanced.answer(),
                        enhanced.factSummary(), enhanced.interpretationNote(),
                        enhanced.uncertainOrMissing(), false, "GEMINI_ENHANCED",
                        enhanced.modelUsed(), cited, enhanced.limitations(),
                        enhanced.followUpQuestions(), SUMMARY_DISCLAIMER, today
                );
            }
        }

        // Deterministic grounded Q&A (works accurately even without GEMINI_API_KEY!)
        return buildDeterministicAnswer(question, qLower, ctx, findings, comparisons, missingInfo, today);
    }

    // -------------------------------------------------------------------------
    // Core Intelligence Builders
    // -------------------------------------------------------------------------

    private ScopedContext loadScopedContext(Long userId, String scope) {
        ScopedContext ctx = new ScopedContext();
        ctx.scope = scope;

        List<FamilyMember> allMembers = familyMemberRepository.findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(userId);
        List<MedicalDocument> allDocs = documentRepository.findAllByUserIdOrderByDocumentDateDescCreatedAtDesc(userId);
        List<Medication> allMeds = medicationRepository.findAllByUserIdOrderByNameAsc(userId);

        LocalDate today = LocalDate.now();
        List<MedicationDose> recentDoses = doseRepository
                .findAllByUserIdAndScheduledDateBetweenOrderByScheduledDateAscScheduledTimeAsc(userId, today.minusDays(29), today);

        if ("SELF".equals(scope)) {
            ctx.patientLabel = "Myself (Account Holder)";
            ctx.documents = allDocs.stream().filter(d -> d.getFamilyMember() == null).toList();
            ctx.allMeds = allMeds.stream().filter(m -> m.getFamilyMember() == null).toList();
            ctx.doses30d = recentDoses.stream().filter(d -> d.getFamilyMember() == null).toList();
            ctx.targetMembers = List.of();
        } else if (!"ALL".equals(scope)) {
            long memberId = Long.parseLong(scope);
            FamilyMember fm = allMembers.stream().filter(m -> m.getId().equals(memberId)).findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Family member not found"));
            ctx.familyMember = fm;
            ctx.patientLabel = fm.getFullName();
            ctx.documents = allDocs.stream().filter(d -> d.getFamilyMember() != null && d.getFamilyMember().getId().equals(memberId)).toList();
            ctx.allMeds = allMeds.stream().filter(m -> m.getFamilyMember() != null && m.getFamilyMember().getId().equals(memberId)).toList();
            ctx.doses30d = recentDoses.stream().filter(d -> d.getFamilyMember() != null && d.getFamilyMember().getId().equals(memberId)).toList();
            ctx.targetMembers = List.of(fm);
        } else {
            ctx.patientLabel = "All Family Records";
            ctx.documents = allDocs;
            ctx.allMeds = allMeds;
            ctx.doses30d = recentDoses;
            ctx.targetMembers = allMembers;
        }

        ctx.verifiedDocCount = (int) ctx.documents.stream().filter(d -> StringUtils.hasText(d.getVerifiedExtractedJson())).count();
        ctx.aiDraftDocCount = (int) ctx.documents.stream().filter(d -> !StringUtils.hasText(d.getVerifiedExtractedJson()) && StringUtils.hasText(d.getAiExtractedJson())).count();
        ctx.activeMeds = ctx.allMeds.stream().filter(m -> m.getStatus() == MedicationStatus.ACTIVE).toList();
        ctx.historicalMeds = ctx.allMeds.stream().filter(m -> m.getStatus() != MedicationStatus.ACTIVE).toList();

        List<Long> medIds = ctx.allMeds.stream().map(Medication::getId).toList();
        ctx.inventoryMap = medIds.isEmpty() ? Map.of() : inventoryRepository.findAllByMedicationIdIn(medIds)
                .stream().collect(Collectors.toMap(i -> i.getMedication().getId(), i -> i));

        long taken = ctx.doses30d.stream().filter(d -> d.getStatus() == DoseStatus.TAKEN).count();
        long outcomes = ctx.doses30d.stream().filter(d ->
                d.getStatus() == DoseStatus.TAKEN || d.getStatus() == DoseStatus.SKIPPED || d.getStatus() == DoseStatus.MISSED
        ).count();
        ctx.takenDoseCount30d = (int) taken;
        ctx.missedDoseCount30d = (int) ctx.doses30d.stream().filter(d -> d.getStatus() == DoseStatus.MISSED).count();
        ctx.skippedDoseCount30d = (int) ctx.doses30d.stream().filter(d -> d.getStatus() == DoseStatus.SKIPPED).count();
        ctx.outcomeDoseCount30d = (int) outcomes;
        ctx.adherencePercent30d = outcomes == 0 ? 0.0 : BigDecimal.valueOf((taken * 100.0) / outcomes)
                .setScale(1, RoundingMode.HALF_UP).doubleValue();

        // Collect allergy notes from family profiles + allergy-category vault docs
        for (FamilyMember fm : ctx.targetMembers) {
            if (StringUtils.hasText(fm.getNotes()) && fm.getNotes().toLowerCase(Locale.ROOT).contains("allerg")) {
                ctx.allergyNotes.add(fm.getFullName() + ": " + fm.getNotes().trim());
                ctx.allergySources.add(new SourceReference(
                        "FAMILY_PROFILE", fm.getId(), fm.getFullName() + " Profile",
                        fm.getUpdatedAt() != null ? fm.getUpdatedAt().toString().substring(0, 10) : "",
                        "Health Notes & Allergies", "USER_RECORDED", "family.html"
                ));
            }
        }
        for (MedicalDocument d : ctx.documents) {
            if (d.getCategory().name().equals("ALLERGY_HISTORY")) {
                ctx.allergyNotes.add(d.getTitle() + " (" + effectiveDocDate(d) + ")");
                ctx.allergySources.add(docSource(d, "Allergy Record"));
            }
        }
        return ctx;
    }

    private List<ExplainedFinding> extractExplainedFindings(ScopedContext ctx) {
        List<ExplainedFinding> out = new ArrayList<>();
        for (MedicalDocument doc : ctx.documents) {
            boolean verified = StringUtils.hasText(doc.getVerifiedExtractedJson());
            String json = verified ? doc.getVerifiedExtractedJson() : doc.getAiExtractedJson();
            if (!StringUtils.hasText(json)) continue;

            try {
                JsonNode root = jsonMapper.readTree(json);
                JsonNode labs = root.path("labResults");
                if (labs.isArray()) {
                    for (JsonNode item : labs) {
                        String test = item.path("testName").asText("").trim();
                        if (test.isEmpty()) continue;
                        String val = item.path("value").asText("").trim();
                        String unit = item.path("unit").asText("").trim();
                        String range = item.path("referenceRange").asText("").trim();
                        String flag = item.path("flag").asText("UNKNOWN").trim();
                        String simple = item.path("simpleExplanation").asText("").trim();
                        if (simple.isEmpty()) {
                            simple = lookupGlossary(test);
                        }
                        String limitation = verified
                                ? "Interpret alongside your full clinical history and doctor's guidance."
                                : "Extracted as an unverified AI draft — please verify against the original document.";

                        out.add(new ExplainedFinding(
                                test,
                                simple,
                                val,
                                unit,
                                range,
                                flag,
                                effectiveDocDate(doc).toString(),
                                "Recorded in " + doc.getCategory().getLabel() + (flag.equals("UNKNOWN") ? "" : " (marked " + flag + " by report)"),
                                limitation,
                                docSource(doc, test)
                        ));
                    }
                }
            } catch (Exception ignored) {
                // Skip malformed JSON safely
            }
        }
        return out;
    }

    private List<ComparisonItem> buildCompatibleComparisons(Long userId, String scope, ScopedContext ctx) {
        List<ComparisonItem> out = new ArrayList<>();
        try {
            List<LabComparisonSeries> seriesList = medicalVaultService.getLabComparisons(userId, scope);
            for (LabComparisonSeries series : seriesList) {
                if (series.measurements() == null || series.measurements().size() < 2) continue;
                var pts = series.measurements().stream()
                        .sorted(Comparator.comparing(LabComparisonSeries.MeasurementPoint::date))
                        .toList();
                var earlier = pts.get(pts.size() - 2);
                var latest = pts.get(pts.size() - 1);

                String direction = "UNCHANGED";
                if (latest.numericValue() > earlier.numericValue()) direction = "INCREASED";
                else if (latest.numericValue() < earlier.numericValue()) direction = "DECREASED";

                double diff = latest.numericValue() - earlier.numericValue();
                String diffStr = BigDecimal.valueOf(diff).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
                String explanation = String.format(
                        "%s changed from %s %s (%s) to %s %s (%s) — a recorded difference of %s%s %s. Both reports share the same unit (%s).",
                        series.testName(), earlier.rawValue(), series.unit(), earlier.date(),
                        latest.rawValue(), series.unit(), latest.date(),
                        diff > 0 ? "+" : "", diffStr, series.unit(), series.unit()
                );

                List<SourceReference> srcs = List.of(
                        new SourceReference("DOCUMENT", earlier.documentId(), earlier.documentTitle(),
                                earlier.date().toString(), series.testName(),
                                earlier.verified() ? "VERIFIED" : "AI_DRAFT", "vault.html"),
                        new SourceReference("DOCUMENT", latest.documentId(), latest.documentTitle(),
                                latest.date().toString(), series.testName(),
                                latest.verified() ? "VERIFIED" : "AI_DRAFT", "vault.html")
                );
                out.add(new ComparisonItem(
                        series.testName(), series.unit(),
                        earlier.date().toString(), earlier.rawValue(),
                        latest.date().toString(), latest.rawValue(),
                        direction, explanation, true, srcs
                ));
            }
        } catch (Exception ex) {
            log.warn("Could not compute lab comparisons: {}", ex.getClass().getSimpleName());
        }
        return out;
    }

    private List<MissingInfoItem> identifyMissingInfo(ScopedContext ctx) {
        List<MissingInfoItem> missing = new ArrayList<>();
        if (ctx.allergyNotes.isEmpty()) {
            missing.add(new MissingInfoItem(
                    "Allergies",
                    "No allergy information is recorded in the selected profile(s) or Medical Vault.",
                    "Missing allergy records do not mean no allergies exist and limit safety context.",
                    "family.html"
            ));
        }
        if (ctx.documents.isEmpty()) {
            missing.add(new MissingInfoItem(
                    "Medical Documents",
                    "No medical reports or prescriptions have been uploaded yet.",
                    "Lab trends and report-based findings cannot be analyzed without source documents.",
                    "vault.html"
            ));
        }
        if (ctx.aiDraftDocCount > 0) {
            missing.add(new MissingInfoItem(
                    "Unverified AI Drafts",
                    ctx.aiDraftDocCount + " document(s) contain unverified AI-extracted details.",
                    "Please review and confirm extracted values in Medical Vault before relying on them.",
                    "vault.html"
            ));
        }
        long medsWithoutDosage = ctx.activeMeds.stream().filter(m -> !StringUtils.hasText(m.getDosage())).count();
        if (medsWithoutDosage > 0) {
            missing.add(new MissingInfoItem(
                    "Medication Dosage",
                    medsWithoutDosage + " active medication(s) are missing dosage instructions.",
                    "Incomplete dosage records reduce clarity during doctor visits.",
                    "medications.html"
            ));
        }
        long medsWithoutRx = ctx.activeMeds.stream().filter(m -> !StringUtils.hasText(m.getPrescribedBy()) && m.getPrescriptionDocument() == null).count();
        if (medsWithoutRx > 0) {
            missing.add(new MissingInfoItem(
                    "Prescription Traceability",
                    medsWithoutRx + " active medication(s) have no doctor name or linked Medical Vault prescription.",
                    "Linking the original prescription keeps summaries fully traceable.",
                    "medications.html"
            ));
        }
        return missing;
    }

    private List<String> buildCorrelations(ScopedContext ctx, List<ComparisonItem> comparisons, List<ExplainedFinding> findings) {
        List<String> corr = new ArrayList<>();
        if (!ctx.documents.isEmpty() && !ctx.activeMeds.isEmpty()) {
            long linked = ctx.activeMeds.stream().filter(m -> m.getPrescriptionDocument() != null).count();
            corr.add(linked > 0
                    ? linked + " active medication(s) are directly linked to source prescriptions stored in Medical Vault."
                    : "You have " + ctx.documents.size() + " stored document(s) and " + ctx.activeMeds.size() + " active medication(s), but none are cross-linked yet.");
        }
        if (!comparisons.isEmpty()) {
            corr.add(comparisons.size() + " laboratory test(s) appear across multiple dated reports with compatible units and were compared chronologically.");
        }
        long flaggedCount = findings.stream().filter(f -> "HIGH".equalsIgnoreCase(f.flag()) || "LOW".equalsIgnoreCase(f.flag()) || "CRITICAL".equalsIgnoreCase(f.flag())).count();
        if (flaggedCount > 0) {
            corr.add(flaggedCount + " extracted measurement(s) are marked HIGH, LOW, or CRITICAL by their original laboratory reports.");
        }
        if (!ctx.historicalMeds.isEmpty()) {
            corr.add(ctx.historicalMeds.size() + " medication(s) are recorded as paused, completed, or archived — separate from currently active medications.");
        }
        return corr;
    }

    private List<InsightItem> buildInsights(
            SummaryType type,
            ScopedContext ctx,
            List<ExplainedFinding> findings,
            List<ComparisonItem> comparisons,
            List<MissingInfoItem> missingInfo
    ) {
        List<InsightItem> out = new ArrayList<>();

        // Medication adherence insight
        if (!ctx.activeMeds.isEmpty() && ctx.outcomeDoseCount30d > 0) {
            List<SourceReference> srcs = medSources(ctx.activeMeds).stream().limit(3).toList();
            out.add(new InsightItem(
                    "30-Day Medication Adherence",
                    "MEDICATION",
                    ctx.takenDoseCount30d + " of " + ctx.outcomeDoseCount30d + " recorded dose outcomes were marked Taken ("
                            + ctx.adherencePercent30d + "%), with " + ctx.missedDoseCount30d + " missed and " + ctx.skippedDoseCount30d + " skipped.",
                    ctx.missedDoseCount30d > 0
                            ? "There are missed doses in the last 30 days worth reviewing for timing convenience."
                            : "All recorded doses over the last 30 days show consistent confirmation.",
                    "Sharing adherence history helps a doctor distinguish between side effects, schedule friction, and treatment response.",
                    ctx.missedDoseCount30d > 0
                            ? "Review reminder times in Medications or note reasons when skipping doses."
                            : "Continue confirming doses when taken.",
                    "HIGH",
                    srcs
            ));
        }

        // Flagged lab insights
        findings.stream()
                .filter(f -> "HIGH".equalsIgnoreCase(f.flag()) || "LOW".equalsIgnoreCase(f.flag()) || "CRITICAL".equalsIgnoreCase(f.flag()))
                .limit(5)
                .forEach(f -> out.add(new InsightItem(
                        f.originalTerm() + " Flagged by Report",
                        "LAB",
                        "Recorded value: " + f.recordedValue() + " " + f.unit()
                                + (StringUtils.hasText(f.referenceRange()) ? " (report range: " + f.referenceRange() + ")" : "")
                                + " on " + f.recordDate() + ".",
                        f.simpleExplanation(),
                        "Values outside the laboratory's reference range are helpful items to review in clinical context.",
                        "Ask your doctor whether this recorded value needs follow-up or repeat testing.",
                        f.source().verificationStatus().equals("VERIFIED") ? "HIGH" : "MEDIUM",
                        List.of(f.source())
                )));

        // Compatible change insights
        comparisons.stream().limit(4).forEach(c -> out.add(new InsightItem(
                c.metricName() + " Trend (" + c.direction() + ")",
                "CHANGE",
                c.explanation(),
                "Unit-compatible records show a chronological shift between the two dates.",
                "Tracking trends over time provides richer context than any single isolated reading.",
                "Share both dated reports with your healthcare provider during your next visit.",
                "HIGH",
                c.sources()
        )));

        // Expiring / low stock safety insight
        LocalDate today = LocalDate.now();
        List<Medication> alertMeds = ctx.activeMeds.stream().filter(m -> {
            MedicationInventory inv = ctx.inventoryMap.get(m.getId());
            if (inv == null) return false;
            boolean low = inv.isStockTrackingEnabled() && inv.getCurrentQuantity() != null && inv.getLowStockThreshold() != null
                    && inv.getCurrentQuantity().compareTo(inv.getLowStockThreshold()) <= 0;
            boolean exp = inv.getExpiryDate() != null && !inv.getExpiryDate().isAfter(today.plusDays(30));
            return low || exp;
        }).toList();
        if (!alertMeds.isEmpty()) {
            out.add(new InsightItem(
                    "Stock & Expiry Attention",
                    "SAFETY",
                    alertMeds.size() + " active medication(s) are running low on stock or approaching/past expiry.",
                    "Keeping track of stock and expiry helps avoid unintended gaps or outdated packs.",
                    "Low inventory or expired medication packaging warrants verification before refilling.",
                    "Check the Inventory tab in Medications and confirm replacement needs with your pharmacist.",
                    "HIGH",
                    medSources(alertMeds).stream().limit(3).toList()
            ));
        }

        // Latest document overview if few insights exist yet
        if (out.isEmpty() && !ctx.documents.isEmpty()) {
            MedicalDocument latest = ctx.documents.get(0);
            out.add(new InsightItem(
                    "Latest Uploaded Document",
                    "CORRELATION",
                    latest.getTitle() + " (" + latest.getCategory().getLabel() + ") dated " + effectiveDocDate(latest) + ".",
                    StringUtils.hasText(latest.getAiSummary())
                            ? latest.getAiSummary()
                            : "This document is stored securely in Medical Vault without structured AI analysis yet.",
                    "Extracting and verifying structured values unlocks automatic unit-safe comparisons.",
                    "Open Medical Vault to verify metadata or run optional AI analysis.",
                    StringUtils.hasText(latest.getVerifiedExtractedJson()) ? "HIGH" : "MEDIUM",
                    List.of(docSource(latest, "Document Overview"))
            ));
        }

        return out;
    }

    private List<String> buildDoctorQuestions(
            ScopedContext ctx,
            List<ExplainedFinding> findings,
            List<ComparisonItem> comparisons,
            List<MissingInfoItem> missingInfo
    ) {
        List<String> qs = new ArrayList<>();
        findings.stream()
                .filter(f -> "HIGH".equalsIgnoreCase(f.flag()) || "LOW".equalsIgnoreCase(f.flag()) || "CRITICAL".equalsIgnoreCase(f.flag()))
                .limit(3)
                .forEach(f -> qs.add("Could you review my " + f.originalTerm() + " result (" + f.recordedValue() + " " + f.unit() + " on " + f.recordDate() + ") in context?"));
        comparisons.stream().limit(2).forEach(c ->
                qs.add("What does the change in " + c.metricName() + " from " + c.earlierValue() + " (" + c.earlierDate() + ") to " + c.latestValue() + " " + c.unit() + " (" + c.latestDate() + ") mean for my follow-up?"));
        if (ctx.missedDoseCount30d > 0) {
            qs.add("I missed " + ctx.missedDoseCount30d + " scheduled dose(s) in the past 30 days — can we simplify my routine?");
        }
        if (ctx.allergyNotes.isEmpty()) {
            qs.add("Can we confirm and document any known allergies in my profile?");
        }
        if (qs.isEmpty()) {
            qs.add("Are there any routine screenings or follow-up tests I should schedule next?");
        }
        return qs;
    }

    private String buildDeterministicExecutiveSummary(
            SummaryType type,
            ScopedContext ctx,
            List<ExplainedFinding> findings,
            List<ComparisonItem> comparisons,
            List<MissingInfoItem> missingInfo
    ) {
        if (ctx.documents.isEmpty() && ctx.allMeds.isEmpty()) {
            return "No medical documents or medications are recorded yet for " + ctx.patientLabel
                    + ". Upload reports in Medical Vault or add medications to generate a source-backed contextual summary.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(type.getLabel()).append(" for ").append(ctx.patientLabel)
                .append(" connects ").append(ctx.documents.size()).append(" stored document(s) (")
                .append(ctx.verifiedDocCount).append(" verified), ")
                .append(ctx.activeMeds.size()).append(" active medication(s), and ")
                .append(ctx.historicalMeds.size()).append(" historical medication record(s).");
        if (ctx.outcomeDoseCount30d > 0) {
            sb.append(" Over the last 30 days, recorded adherence is ").append(ctx.adherencePercent30d)
                    .append("% (").append(ctx.takenDoseCount30d).append(" taken, ").append(ctx.missedDoseCount30d).append(" missed).");
        }
        if (!comparisons.isEmpty()) {
            sb.append(" ").append(comparisons.size()).append(" unit-compatible lab metric(s) were compared across dates.");
        }
        if (!missingInfo.isEmpty()) {
            sb.append(" ").append(missingInfo.size()).append(" gap(s) in available context are explicitly flagged below.");
        }
        return sb.toString();
    }

    private AskRecordsResponse buildDeterministicAnswer(
            String question,
            String qLower,
            ScopedContext ctx,
            List<ExplainedFinding> findings,
            List<ComparisonItem> comparisons,
            List<MissingInfoItem> missingInfo,
            LocalDate today
    ) {
        if (qLower.contains("missing")) {
            String ans = missingInfo.isEmpty()
                    ? "No major profile gaps were detected across your available records."
                    : "I found " + missingInfo.size() + " missing or incomplete area(s): "
                    + missingInfo.stream().map(m -> m.area() + " (" + m.message() + ")").collect(Collectors.joining(" | "));
            return new AskRecordsResponse(
                    question, "MISSING_INFO", ans,
                    missingInfo.size() + " gap(s) identified from current records.",
                    "Completing missing items improves future summary reliability.",
                    !missingInfo.isEmpty(), false, "EVIDENCE_RETRIEVAL", null, List.of(),
                    List.of("This checks profile completeness only."),
                    List.of("What should I discuss with my doctor?"), SUMMARY_DISCLAIMER, today
            );
        }

        if (qLower.contains("medication") || qLower.contains("medicine") || qLower.contains("taking") || qLower.contains("prescription")) {
            if (ctx.allMeds.isEmpty()) {
                return new AskRecordsResponse(
                        question, "MEDICATION_QUERY",
                        "No medications are currently recorded for " + ctx.patientLabel + ".",
                        "0 medication records found.", "Add prescriptions inside Medications to track them here.",
                        true, false, "EVIDENCE_RETRIEVAL", null, List.of(), List.of(),
                        List.of("Which medical information is missing from my profile?"), SUMMARY_DISCLAIMER, today
                );
            }
            String active = ctx.activeMeds.isEmpty() ? "None"
                    : ctx.activeMeds.stream().map(m -> m.getName() + (StringUtils.hasText(m.getDosage()) ? " (" + m.getDosage() + ")" : "")).collect(Collectors.joining(", "));
            String hist = ctx.historicalMeds.isEmpty() ? "None"
                    : ctx.historicalMeds.stream().map(m -> m.getName() + " [" + m.getStatus().getLabel() + "]").collect(Collectors.joining(", "));
            return new AskRecordsResponse(
                    question, "MEDICATION_QUERY",
                    "Active medications: " + active + ". Historical/inactive medications: " + hist + ".",
                    ctx.activeMeds.size() + " active, " + ctx.historicalMeds.size() + " historical.",
                    "Always verify current dosage instructions against your original prescription.",
                    false, false, "EVIDENCE_RETRIEVAL", null, medSources(ctx.allMeds), List.of(),
                    List.of("What should I discuss with my doctor?"), SUMMARY_DISCLAIMER, today
            );
        }

        if (qLower.contains("compare") || qLower.contains("change") || qLower.contains("trend") || qLower.contains("blood")) {
            if (comparisons.isEmpty()) {
                return new AskRecordsResponse(
                        question, "COMPARISON_QUERY",
                        "I couldn't find two or more unit-compatible laboratory results for comparison yet.",
                        "0 compatible multi-date lab pairs available.",
                        "Incompatible units or unverified reports are never compared automatically.",
                        true, false, "EVIDENCE_RETRIEVAL", null, selectRelevantSources(qLower, ctx, findings),
                        List.of("Upload and verify dated lab reports in Medical Vault to enable safe comparisons."),
                        List.of("Show important findings from my latest medical report."), SUMMARY_DISCLAIMER, today
                );
            }
            String ans = comparisons.stream().limit(5).map(ComparisonItem::explanation).collect(Collectors.joining(" "));
            List<SourceReference> srcs = comparisons.stream().flatMap(c -> c.sources().stream()).toList();
            return new AskRecordsResponse(
                    question, "COMPARISON_QUERY", ans,
                    comparisons.size() + " unit-compatible lab metric(s) compared.",
                    "Changes are reported strictly from original values and matching units.",
                    false, false, "EVIDENCE_RETRIEVAL", null, srcs, List.of(),
                    List.of("What should I discuss with my doctor?"), SUMMARY_DISCLAIMER, today
            );
        }

        if (qLower.contains("doctor") || qLower.contains("discuss") || qLower.contains("ask")) {
            List<String> qs = buildDoctorQuestions(ctx, findings, comparisons, missingInfo);
            return new AskRecordsResponse(
                    question, "DOCTOR_PREP",
                    "Suggested topics to review with your doctor: " + String.join(" • ", qs),
                    "Generated from your flagged findings, compatible trends, adherence, and missing context.",
                    "These are discussion prompts only — not medical advice.",
                    false, false, "EVIDENCE_RETRIEVAL", null, selectRelevantSources(qLower, ctx, findings), List.of(),
                    List.of("Summarize my medical history."), SUMMARY_DISCLAIMER, today
            );
        }

        // Default overview answer
        String summary = buildDeterministicExecutiveSummary(SummaryType.COMPREHENSIVE, ctx, findings, comparisons, missingInfo);
        return new AskRecordsResponse(
                question, "GENERAL_SUMMARY", summary,
                ctx.documents.size() + " document(s), " + ctx.activeMeds.size() + " active medication(s).",
                geminiEnhancer.isConfigured()
                        ? "Generated from structured records."
                        : "Using grounded structured retrieval (configure GEMINI_API_KEY for natural-language AI answers).",
                ctx.documents.isEmpty() && ctx.allMeds.isEmpty(), false,
                "EVIDENCE_RETRIEVAL", null, selectRelevantSources(qLower, ctx, findings), List.of(),
                List.of("What has changed in my health records recently?", "Which medications are currently recorded?", "Which medical information is missing from my profile?"),
                SUMMARY_DISCLAIMER, today
        );
    }

    // -------------------------------------------------------------------------
    // Freshness / Continuous Context Awareness
    // -------------------------------------------------------------------------

    private FreshnessStatus computeFreshness(Long userId, String scope, ScopedContext ctx) {
        Optional<HealthSummary> latest = summaryRepository
                .findFirstByUserIdAndFamilyMemberScopeOrderByCreatedAtDesc(userId, scope);
        if (latest.isEmpty()) {
            return new FreshnessStatus(
                    false, false, null, ctx.documents.size(), ctx.allMeds.size(), ctx.outcomeDoseCount30d,
                    List.of(), "No summary has been generated yet for this scope."
            );
        }
        return computeFreshnessAgainst(latest.get(), ctx);
    }

    private FreshnessStatus computeFreshnessAgainst(HealthSummary s, ScopedContext ctx) {
        Set<Long> prevDocIds = readLongSet(s.getIncludedDocIdsJson());
        Set<Long> prevMedIds = readLongSet(s.getIncludedMedIdsJson());

        List<String> newTitles = new ArrayList<>();
        int newDocs = 0;
        for (MedicalDocument d : ctx.documents) {
            if (!prevDocIds.contains(d.getId())) {
                newDocs++;
                if (newTitles.size() < 5) newTitles.add("Document: " + d.getTitle());
            }
        }
        int newMeds = 0;
        for (Medication m : ctx.allMeds) {
            if (!prevMedIds.contains(m.getId())) {
                newMeds++;
                if (newTitles.size() < 5) newTitles.add("Medication: " + m.getName());
            }
        }
        int newDoses = Math.max(0, ctx.outcomeDoseCount30d - s.getDoseOutcomeCount());
        boolean upToDate = newDocs == 0 && newMeds == 0 && newDoses == 0;
        String msg = upToDate
                ? "Up to date — reflects all currently available records."
                : "New health data added since this summary (" + newDocs + " document(s), "
                + newMeds + " medication(s), " + newDoses + " dose record(s)). Regenerate for the latest view.";

        return new FreshnessStatus(true, upToDate, s.getCreatedAt(), newDocs, newMeds, newDoses, newTitles, msg);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void registerSources(ScopedContext ctx, List<SourceReference> allSources, Set<String> keys) {
        for (MedicalDocument d : ctx.documents) {
            SourceReference ref = docSource(d, d.getCategory().getLabel());
            allSources.add(ref);
            keys.add(SummaryQualityValidator.sourceKey(ref));
        }
        for (Medication m : ctx.allMeds) {
            SourceReference ref = medSource(m);
            allSources.add(ref);
            keys.add(SummaryQualityValidator.sourceKey(ref));
        }
        for (SourceReference a : ctx.allergySources) {
            allSources.add(a);
            keys.add(SummaryQualityValidator.sourceKey(a));
        }
    }

    private List<SourceReference> selectRelevantSources(String qLower, ScopedContext ctx, List<ExplainedFinding> findings) {
        List<SourceReference> out = new ArrayList<>();
        ctx.documents.stream().limit(4).forEach(d -> out.add(docSource(d, d.getCategory().getLabel())));
        ctx.activeMeds.stream().limit(4).forEach(m -> out.add(medSource(m)));
        return out;
    }

    private SourceReference docSource(MedicalDocument d, String section) {
        String ver = StringUtils.hasText(d.getVerifiedExtractedJson()) ? "VERIFIED"
                : StringUtils.hasText(d.getAiExtractedJson()) ? "AI_DRAFT" : "USER_RECORDED";
        return new SourceReference("DOCUMENT", d.getId(), d.getTitle(), effectiveDocDate(d).toString(), section, ver, "vault.html");
    }

    private SourceReference medSource(Medication m) {
        return new SourceReference("MEDICATION", m.getId(), m.getName(),
                m.getStartDate() != null ? m.getStartDate().toString() : "",
                m.getStatus().getLabel(), "USER_RECORDED", "medications.html");
    }

    private List<SourceReference> medSources(List<Medication> meds) {
        return meds.stream().map(this::medSource).toList();
    }

    private LocalDate effectiveDocDate(MedicalDocument d) {
        if (d.getDocumentDate() != null) return d.getDocumentDate();
        if (d.getCreatedAt() != null) return d.getCreatedAt().toString().length() >= 10
                ? LocalDate.parse(d.getCreatedAt().toString().substring(0, 10)) : LocalDate.now();
        return LocalDate.now();
    }

    private List<MemberOption> buildMemberOptions(Long userId) {
        List<FamilyMember> members = familyMemberRepository.findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(userId);
        List<MedicalDocument> docs = documentRepository.findAllByUserIdOrderByDocumentDateDescCreatedAtDesc(userId);
        List<Medication> meds = medicationRepository.findAllByUserIdAndStatus(userId, MedicationStatus.ACTIVE);

        List<MemberOption> options = new ArrayList<>();
        options.add(new MemberOption("ALL", "All Family Records", "ALL", docs.size(), meds.size()));
        options.add(new MemberOption("SELF", "Myself", "SELF",
                (int) docs.stream().filter(d -> d.getFamilyMember() == null).count(),
                (int) meds.stream().filter(m -> m.getFamilyMember() == null).count()));
        for (FamilyMember fm : members) {
            options.add(new MemberOption(
                    String.valueOf(fm.getId()), fm.getFullName(), fm.getRelationship().name(),
                    (int) docs.stream().filter(d -> d.getFamilyMember() != null && fm.getId().equals(d.getFamilyMember().getId())).count(),
                    (int) meds.stream().filter(m -> m.getFamilyMember() != null && fm.getId().equals(m.getFamilyMember().getId())).count()
            ));
        }
        return options;
    }

    private String buildGroundedEvidenceJson(
            ScopedContext ctx,
            List<ExplainedFinding> findings,
            List<ComparisonItem> comparisons,
            List<MissingInfoItem> missingInfo
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("patientLabel", ctx.patientLabel);
        m.put("documents", ctx.documents.stream().limit(15).map(d -> Map.of(
                "title", d.getTitle(),
                "category", d.getCategory().getLabel(),
                "date", effectiveDocDate(d).toString(),
                "verified", StringUtils.hasText(d.getVerifiedExtractedJson()),
                "summary", d.getAiSummary() == null ? "" : d.getAiSummary()
        )).toList());
        m.put("activeMedications", ctx.activeMeds.stream().map(med -> Map.of(
                "name", med.getName(),
                "dosage", med.getDosage() == null ? "missing" : med.getDosage(),
                "mealInstruction", med.getMealInstruction().getLabel()
        )).toList());
        m.put("historicalMedications", ctx.historicalMeds.stream().map(med -> Map.of(
                "name", med.getName(),
                "status", med.getStatus().getLabel()
        )).toList());
        m.put("adherence30d", Map.of(
                "percent", ctx.adherencePercent30d,
                "taken", ctx.takenDoseCount30d,
                "missed", ctx.missedDoseCount30d,
                "skipped", ctx.skippedDoseCount30d
        ));
        m.put("allergyNotes", ctx.allergyNotes);
        m.put("labFindings", findings.stream().limit(25).toList());
        m.put("compatibleComparisons", comparisons);
        m.put("missingInformation", missingInfo);
        return writeJson(m);
    }

    private String detectIntent(String qLower) {
        if (qLower.contains("compare") || qLower.contains("change")) return "COMPARISON_QUERY";
        if (qLower.contains("medication") || qLower.contains("medicine")) return "MEDICATION_QUERY";
        if (qLower.contains("doctor") || qLower.contains("discuss")) return "DOCTOR_PREP";
        if (qLower.contains("missing")) return "MISSING_INFO";
        return "GENERAL_SUMMARY";
    }

    private String normalizeScope(String raw) {
        if (!StringUtils.hasText(raw)) return "ALL";
        String trimmed = raw.trim();
        if ("ALL".equalsIgnoreCase(trimmed) || "SELF".equalsIgnoreCase(trimmed)) {
            return trimmed.toUpperCase(Locale.ROOT);
        }
        try {
            Long.parseLong(trimmed);
            return trimmed;
        } catch (NumberFormatException ex) {
            throw new BadRequestException("Invalid family member scope");
        }
    }

    private String lookupGlossary(String term) {
        String key = term.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> e : TERM_GLOSSARY.entrySet()) {
            if (key.contains(e.getKey())) return e.getValue();
        }
        return "A laboratory measurement recorded on your report. Ask your doctor how it relates to your personal health context.";
    }

    private static Map<String, String> buildGlossary() {
        Map<String, String> g = new HashMap<>();
        g.put("hba1c", "Reflects average blood sugar levels over roughly the past 2–3 months.");
        g.put("glucose", "Measures the amount of sugar in the blood at the time of the test.");
        g.put("hemoglobin", "A protein in red blood cells that carries oxygen throughout the body.");
        g.put("creatinine", "A waste product filtered by the kidneys; often used to help assess kidney function.");
        g.put("cholesterol", "A waxy fat-like substance carried in the blood; evaluated together with HDL, LDL, and triglycerides.");
        g.put("tsh", "Thyroid-stimulating hormone, which helps monitor thyroid gland activity.");
        g.put("vitamin d", "Measures vitamin D level, which supports bone and immune health.");
        g.put("vitamin b12", "Supports nerve function and red blood cell production.");
        g.put("wbc", "White blood cell count, involved in the body's immune response.");
        g.put("platelet", "Cell fragments that help blood clot properly.");
        return g;
    }

    private String writeJson(Object obj) {
        try {
            return jsonMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private Set<Long> readLongSet(String json) {
        Set<Long> out = new HashSet<>();
        if (!StringUtils.hasText(json)) return out;
        try {
            JsonNode arr = jsonMapper.readTree(json);
            if (arr.isArray()) {
                for (JsonNode n : arr) out.add(n.asLong());
            }
        } catch (Exception ignored) {}
        return out;
    }

    private <T> List<T> readList(JsonNode node, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                try {
                    out.add(jsonMapper.treeToValue(item, type));
                } catch (Exception ignored) {}
            }
        }
        return out;
    }

    private List<String> readStrings(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                String v = item.asText("").trim();
                if (!v.isEmpty()) out.add(v);
            }
        }
        return out;
    }

    private static class ScopedContext {
        String scope = "ALL";
        FamilyMember familyMember;
        String patientLabel = "All Family Records";
        List<FamilyMember> targetMembers = List.of();
        List<MedicalDocument> documents = List.of();
        List<Medication> allMeds = List.of();
        List<Medication> activeMeds = List.of();
        List<Medication> historicalMeds = List.of();
        List<MedicationDose> doses30d = List.of();
        Map<Long, MedicationInventory> inventoryMap = Map.of();
        int verifiedDocCount;
        int aiDraftDocCount;
        int takenDoseCount30d;
        int missedDoseCount30d;
        int skippedDoseCount30d;
        int outcomeDoseCount30d;
        double adherencePercent30d;
        List<String> allergyNotes = new ArrayList<>();
        List<SourceReference> allergySources = new ArrayList<>();
    }
}
