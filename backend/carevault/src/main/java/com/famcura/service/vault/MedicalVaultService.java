package com.famcura.service.vault;

import com.famcura.dto.vault.AiAnalysisResponse;
import com.famcura.dto.vault.ConfirmAiExtractionRequest;
import com.famcura.dto.vault.LabComparisonSeries;
import com.famcura.dto.vault.MedicalDocumentResponse;
import com.famcura.dto.vault.UpdateDocumentMetadataRequest;
import com.famcura.dto.vault.VaultPageResponse;
import com.famcura.dto.vault.VaultStatsResponse;
import com.famcura.dto.vault.VaultTimelineGroup;
import com.famcura.entity.DocumentCategory;
import com.famcura.entity.DocumentProcessingStatus;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.MedicalDocument;
import com.famcura.entity.User;
import com.famcura.entity.VaultAuditAction;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ConflictException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.exception.StorageException;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.UserRepository;
import com.famcura.service.storage.FileStorageService;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Core business logic for the FamCura AI Medical Vault.
 *
 * Security guarantees:
 * - Every query strictly enforces {@code userId} ownership derived from the JWT principal.
 * - Family member associations are verified against the same {@code userId}.
 * - Accessing another user's document or member ID returns 404 Not Found (no IDOR leak).
 * - Binary files live exclusively behind {@link FileStorageService}; never in MySQL or public folders.
 * - AI analysis only runs on explicit user request and never auto-overwrites verified records.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MedicalVaultService {

    private static final List<DocumentCategory> PRESCRIPTION_CATEGORIES = List.of(
            DocumentCategory.PRESCRIPTION
    );
    private static final List<DocumentCategory> LAB_CATEGORIES = List.of(
            DocumentCategory.BLOOD_TEST_REPORT,
            DocumentCategory.LABORATORY_REPORT
    );
    private static final List<DocumentCategory> IMAGING_CATEGORIES = List.of(
            DocumentCategory.RADIOLOGY_IMAGING_REPORT,
            DocumentCategory.X_RAY_REPORT,
            DocumentCategory.MRI_REPORT,
            DocumentCategory.CT_SCAN_REPORT
    );
    private static final List<DocumentCategory> HOSPITAL_CATEGORIES = List.of(
            DocumentCategory.HOSPITAL_DISCHARGE_SUMMARY,
            DocumentCategory.DOCTOR_CONSULTATION_RECORD,
            DocumentCategory.SURGERY_OPERATION_RECORD
    );

    private static final DateTimeFormatter MONTH_LABEL_FMT = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

    private final MedicalDocumentRepository documentRepository;
    private final FamilyMemberRepository familyMemberRepository;
    private final UserRepository userRepository;
    private final FileStorageService fileStorageService;
    private final MedicalFileValidator fileValidator;
    private final MedicalVaultAuditService auditService;
    private final GeminiDocumentAnalysisService geminiService;
    private final JsonMapper jsonMapper;

    @Transactional
    public MedicalDocumentResponse upload(
            Long currentUserId,
            MultipartFile file,
            String title,
            Long familyMemberId,
            DocumentCategory category,
            String doctorName,
            String facilityName,
            LocalDate documentDate,
            String diagnosis,
            String notes,
            String tags,
            boolean allowDuplicate
    ) {
        User owner = userRepository.findById(currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found"));

        FamilyMember member = resolveOwnedFamilyMember(currentUserId, familyMemberId);
        MedicalFileValidator.ValidatedFile validated = fileValidator.validateAndFingerprint(file);

        if (!allowDuplicate) {
            Optional<MedicalDocument> existing = documentRepository
                    .findFirstByUserIdAndSha256Hash(currentUserId, validated.sha256Hash());
            if (existing.isPresent()) {
                throw new ConflictException(
                        "A matching file already exists in your vault: \"" + existing.get().getTitle()
                                + "\". You can review it or choose Upload Anyway."
                );
            }
        }

        if (documentDate != null && documentDate.isAfter(LocalDate.now())) {
            throw new BadRequestException("Medical document date cannot be in the future.");
        }

        String resolvedTitle = resolveTitle(title, validated.sanitizedFilename());
        DocumentCategory resolvedCategory = category == null ? DocumentCategory.OTHER : category;

        String subdirectory = "users/" + currentUserId + "/medical-vault";
        String storageKey = fileStorageService.store(file, subdirectory);

        MedicalDocument document = MedicalDocument.builder()
                .user(owner)
                .familyMember(member)
                .title(resolvedTitle)
                .originalFilename(validated.sanitizedFilename())
                .storageKey(storageKey)
                .contentType(validated.contentType())
                .fileSizeBytes(validated.sizeBytes())
                .sha256Hash(validated.sha256Hash())
                .category(resolvedCategory)
                .doctorName(trimToNull(doctorName, 150))
                .facilityName(trimToNull(facilityName, 180))
                .documentDate(documentDate)
                .diagnosis(trimToNull(diagnosis, 500))
                .notes(trimToNull(notes, 5000))
                .tags(normalizeTags(tags))
                .processingStatus(DocumentProcessingStatus.UPLOADED)
                .build();

        MedicalDocument saved;
        try {
            saved = documentRepository.save(document);
        } catch (RuntimeException ex) {
            // Clean up stored binary if database persistence fails.
            safeDeleteStoredFile(storageKey);
            throw ex;
        }

        auditService.record(currentUserId, saved.getId(), VaultAuditAction.UPLOAD, "SUCCESS",
                "category=" + resolvedCategory.name() + ",size=" + validated.sizeBytes());
        return MedicalDocumentResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public VaultStatsResponse getStats(Long currentUserId) {
        long total = documentRepository.countByUserId(currentUserId);
        long prescriptions = documentRepository.countByUserIdAndCategoryIn(currentUserId, PRESCRIPTION_CATEGORIES);
        long labs = documentRepository.countByUserIdAndCategoryIn(currentUserId, LAB_CATEGORIES);
        long imaging = documentRepository.countByUserIdAndCategoryIn(currentUserId, IMAGING_CATEGORIES);
        long hospital = documentRepository.countByUserIdAndCategoryIn(currentUserId, HOSPITAL_CATEGORIES);
        long membersWithRecords = documentRepository.countDistinctActiveFamilyMembersWithDocuments(currentUserId);
        long myRecords = documentRepository.countByUserIdAndFamilyMemberIsNull(currentUserId);
        long recentlyAdded = documentRepository.countByUserIdAndCreatedAtAfter(
                currentUserId,
                Instant.now().minus(30, ChronoUnit.DAYS)
        );

        Map<Long, Long> groupedCounts = new HashMap<>();
        for (Object[] row : documentRepository.countDocumentsGroupedByFamilyMember(currentUserId)) {
            if (row[0] instanceof Long memberId && row[1] instanceof Long cnt) {
                groupedCounts.put(memberId, cnt);
            }
        }

        List<VaultStatsResponse.MemberDocumentCount> memberCounts = familyMemberRepository
                .findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(currentUserId)
                .stream()
                .map(m -> new VaultStatsResponse.MemberDocumentCount(
                        m.getId(),
                        m.getFullName(),
                        m.getRelationship().name(),
                        m.getProfileImageUrl(),
                        groupedCounts.getOrDefault(m.getId(), 0L)
                ))
                .toList();

        List<MedicalDocumentResponse> recentActivity = documentRepository
                .findTop8ByUserIdOrderByCreatedAtDesc(currentUserId)
                .stream()
                .map(MedicalDocumentResponse::from)
                .toList();

        return new VaultStatsResponse(
                total,
                prescriptions,
                labs,
                imaging,
                hospital,
                membersWithRecords,
                myRecords,
                recentlyAdded,
                fileValidator.getMaxFileSizeBytes(),
                geminiService.isConfigured(),
                memberCounts,
                recentActivity
        );
    }

    @Transactional(readOnly = true)
    public VaultPageResponse<MedicalDocumentResponse> searchDocuments(
            Long currentUserId,
            String query,
            DocumentCategory category,
            String group,
            String familyMemberScope,
            LocalDate dateFrom,
            LocalDate dateTo,
            String tag,
            String sortParam,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 50);
        Pageable pageable = PageRequest.of(safePage, safeSize, buildSort(sortParam));

        Long scopedMemberId = null;
        boolean selfOnly = false;
        if (StringUtils.hasText(familyMemberScope)) {
            String scope = familyMemberScope.trim();
            if ("self".equalsIgnoreCase(scope)) {
                selfOnly = true;
            } else if (!"all".equalsIgnoreCase(scope)) {
                try {
                    scopedMemberId = Long.parseLong(scope);
                } catch (NumberFormatException ex) {
                    throw new BadRequestException("Invalid family member filter.");
                }
                // Verify ownership immediately so probing another user's ID never leaks existence.
                resolveOwnedFamilyMember(currentUserId, scopedMemberId);
            }
        }

        final Long targetMemberId = scopedMemberId;
        final boolean targetSelfOnly = selfOnly;

        Specification<MedicalDocument> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("user").get("id"), currentUserId));

            if (targetSelfOnly) {
                predicates.add(cb.isNull(root.get("familyMember")));
            } else if (targetMemberId != null) {
                predicates.add(cb.equal(root.get("familyMember").get("id"), targetMemberId));
            }

            if (category != null) {
                predicates.add(cb.equal(root.get("category"), category));
            } else if (StringUtils.hasText(group)) {
                List<DocumentCategory> groupCategories = categoriesForGroup(group.trim().toUpperCase(Locale.ROOT));
                if (!groupCategories.isEmpty()) {
                    predicates.add(root.get("category").in(groupCategories));
                }
            }

            if (dateFrom != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("documentDate"), dateFrom));
            }
            if (dateTo != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("documentDate"), dateTo));
            }

            if (StringUtils.hasText(tag)) {
                String tagLike = "%" + tag.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.like(cb.lower(cb.coalesce(root.get("tags"), "")), tagLike));
            }

            if (StringUtils.hasText(query)) {
                String like = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("title"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("doctorName"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("facilityName"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("diagnosis"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("tags"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("notes"), "")), like)
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<MedicalDocument> result = documentRepository.findAll(spec, pageable);
        List<MedicalDocumentResponse> items = result.getContent().stream()
                .map(MedicalDocumentResponse::from)
                .toList();

        return new VaultPageResponse<>(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }

    @Transactional(readOnly = true)
    public MedicalDocumentResponse getById(Long currentUserId, Long documentId) {
        MedicalDocument doc = findOwnedDocument(currentUserId, documentId);
        return MedicalDocumentResponse.from(doc);
    }

    @Transactional
    public MedicalDocumentResponse updateMetadata(
            Long currentUserId,
            Long documentId,
            UpdateDocumentMetadataRequest request
    ) {
        MedicalDocument doc = findOwnedDocument(currentUserId, documentId);

        if (Boolean.TRUE.equals(request.assignToSelf())) {
            doc.setFamilyMember(null);
        } else if (request.familyMemberId() != null) {
            doc.setFamilyMember(resolveOwnedFamilyMember(currentUserId, request.familyMemberId()));
        }

        doc.setTitle(request.title().trim());
        doc.setCategory(request.category());
        doc.setDoctorName(trimToNull(request.doctorName(), 150));
        doc.setFacilityName(trimToNull(request.facilityName(), 180));
        doc.setDocumentDate(request.documentDate());
        doc.setDiagnosis(trimToNull(request.diagnosis(), 500));
        doc.setNotes(trimToNull(request.notes(), 5000));
        doc.setTags(normalizeTags(request.tags()));

        MedicalDocument saved = documentRepository.save(doc);
        auditService.record(currentUserId, saved.getId(), VaultAuditAction.UPDATE_METADATA, "SUCCESS",
                "category=" + saved.getCategory().name());
        return MedicalDocumentResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public LoadedDocument loadDocumentResource(Long currentUserId, Long documentId, boolean download) {
        MedicalDocument doc = findOwnedDocument(currentUserId, documentId);
        Resource resource = fileStorageService.load(doc.getStorageKey());
        auditService.record(
                currentUserId,
                doc.getId(),
                download ? VaultAuditAction.DOWNLOAD : VaultAuditAction.PREVIEW,
                "SUCCESS",
                "contentType=" + doc.getContentType()
        );
        return new LoadedDocument(resource, doc.getOriginalFilename(), doc.getContentType(), doc.getFileSizeBytes());
    }

    @Transactional
    public void delete(Long currentUserId, Long documentId) {
        MedicalDocument doc = findOwnedDocument(currentUserId, documentId);
        String storageKey = doc.getStorageKey();

        documentRepository.delete(doc);
        documentRepository.flush();

        try {
            fileStorageService.delete(storageKey);
        } catch (StorageException ex) {
            log.warn("Deleted DB record docId={} for userId={}, but storage deletion reported an error",
                    documentId, currentUserId);
            auditService.record(currentUserId, documentId, VaultAuditAction.DELETE, "PARTIAL",
                    "db_deleted_storage_cleanup_failed");
            return;
        }

        auditService.record(currentUserId, documentId, VaultAuditAction.DELETE, "SUCCESS", "db_and_file_deleted");
    }

    @Transactional(readOnly = true)
    public List<VaultTimelineGroup> getTimeline(Long currentUserId, String familyMemberScope) {
        List<MedicalDocument> docs = loadScopedDocuments(currentUserId, familyMemberScope);

        Map<YearMonth, List<MedicalDocumentResponse>> grouped = new LinkedHashMap<>();
        List<MedicalDocument> sorted = docs.stream()
                .sorted(Comparator.comparing(this::effectiveDate).reversed()
                        .thenComparing(MedicalDocument::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        for (MedicalDocument doc : sorted) {
            YearMonth ym = YearMonth.from(effectiveDate(doc));
            grouped.computeIfAbsent(ym, k -> new ArrayList<>()).add(MedicalDocumentResponse.from(doc));
        }

        return grouped.entrySet().stream()
                .map(e -> new VaultTimelineGroup(
                        e.getKey().toString(),
                        e.getKey().format(MONTH_LABEL_FMT),
                        e.getValue()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<LabComparisonSeries> getLabComparisons(Long currentUserId, String familyMemberScope) {
        List<MedicalDocument> docs = loadScopedDocuments(currentUserId, familyMemberScope);

        // Key = normalizedTestName + "||" + normalizedUnit (never mix incompatible units!)
        Map<String, List<LabComparisonSeries.MeasurementPoint>> seriesMap = new LinkedHashMap<>();
        Map<String, String> displayNames = new HashMap<>();
        Map<String, String> displayUnits = new HashMap<>();
        Map<String, String> refRanges = new HashMap<>();

        for (MedicalDocument doc : docs) {
            boolean isVerified = StringUtils.hasText(doc.getVerifiedExtractedJson());
            String sourceJson = isVerified ? doc.getVerifiedExtractedJson() : doc.getAiExtractedJson();
            if (!StringUtils.hasText(sourceJson)) {
                continue;
            }
            try {
                JsonNode root = jsonMapper.readTree(sourceJson);
                JsonNode labResults = root.path("labResults");
                if (!labResults.isArray()) {
                    continue;
                }
                LocalDate date = effectiveDate(doc);
                String memberName = doc.getFamilyMember() == null
                        ? "My Medical Records"
                        : doc.getFamilyMember().getFullName();

                for (JsonNode item : labResults) {
                    String testName = textOrNull(item, "testName");
                    String unit = textOrNull(item, "unit");
                    Double numeric = extractNumeric(item);
                    if (testName == null || unit == null || numeric == null) {
                        continue;
                    }
                    String key = normalizeMetricKey(testName) + "||" + normalizeMetricKey(unit);
                    displayNames.putIfAbsent(key, testName.trim());
                    displayUnits.putIfAbsent(key, unit.trim());
                    String refRange = textOrNull(item, "referenceRange");
                    if (refRange != null) {
                        refRanges.putIfAbsent(key, refRange);
                    }
                    String rawVal = textOrNull(item, "value");
                    String flag = textOrNull(item, "flag");
                    seriesMap.computeIfAbsent(key, k -> new ArrayList<>()).add(
                            new LabComparisonSeries.MeasurementPoint(
                                    doc.getId(),
                                    doc.getTitle(),
                                    memberName,
                                    date,
                                    numeric,
                                    rawVal == null ? String.valueOf(numeric) : rawVal,
                                    flag == null ? "UNKNOWN" : flag,
                                    isVerified
                            )
                    );
                }
            } catch (Exception ignored) {
                // Skip malformed JSON gracefully rather than failing the whole comparison view.
            }
        }

        List<LabComparisonSeries> result = new ArrayList<>();
        for (Map.Entry<String, List<LabComparisonSeries.MeasurementPoint>> entry : seriesMap.entrySet()) {
            List<LabComparisonSeries.MeasurementPoint> pts = entry.getValue();
            if (pts.size() < 2) {
                continue;
            }
            pts.sort(Comparator.comparing(LabComparisonSeries.MeasurementPoint::date));
            String k = entry.getKey();
            result.add(new LabComparisonSeries(
                    displayNames.get(k),
                    displayUnits.get(k),
                    refRanges.get(k),
                    pts
            ));
        }
        return result;
    }

    @Transactional
    public AiAnalysisResponse analyzeWithAi(Long currentUserId, Long documentId) {
        MedicalDocument doc = findOwnedDocument(currentUserId, documentId);
        auditService.record(currentUserId, doc.getId(), VaultAuditAction.AI_ANALYZE_REQUEST, "STARTED",
                "contentType=" + doc.getContentType());

        if (!geminiService.isConfigured()) {
            if (doc.getProcessingStatus() == DocumentProcessingStatus.UPLOADED) {
                doc.setProcessingStatus(DocumentProcessingStatus.AI_UNAVAILABLE);
                documentRepository.save(doc);
            }
            auditService.record(currentUserId, doc.getId(), VaultAuditAction.AI_ANALYZE_UNAVAILABLE, "SKIPPED",
                    "gemini_not_configured");
            return new AiAnalysisResponse(
                    DocumentProcessingStatus.AI_UNAVAILABLE,
                    false,
                    "AI document analysis is currently unavailable because Gemini AI is not configured on this server. "
                            + "You can still view, download, and manually edit all metadata.",
                    GeminiDocumentAnalysisService.MEDICAL_DISCLAIMER,
                    null,
                    null,
                    MedicalDocumentResponse.from(doc)
            );
        }

        byte[] fileBytes;
        try {
            Resource resource = fileStorageService.load(doc.getStorageKey());
            try (InputStream in = resource.getInputStream()) {
                fileBytes = in.readAllBytes();
            }
        } catch (IOException | RuntimeException ex) {
            doc.setProcessingStatus(DocumentProcessingStatus.AI_FAILED);
            documentRepository.save(doc);
            auditService.record(currentUserId, doc.getId(), VaultAuditAction.AI_ANALYZE_FAILED, "ERROR",
                    "storage_read_failed");
            return new AiAnalysisResponse(
                    DocumentProcessingStatus.AI_FAILED,
                    true,
                    "Could not read the stored document for AI analysis.",
                    GeminiDocumentAnalysisService.MEDICAL_DISCLAIMER,
                    null,
                    null,
                    MedicalDocumentResponse.from(doc)
            );
        }

        GeminiDocumentAnalysisService.AnalysisOutcome outcome =
                geminiService.analyzeDocument(fileBytes, doc.getContentType());
        Instant now = Instant.now();

        if (outcome.status() == GeminiDocumentAnalysisService.AnalysisOutcome.Status.SUCCESS) {
            // IMPORTANT: Store as AI suggestion only — never overwrite verifiedExtractedJson or metadata!
            doc.setAiSummary(outcome.summary());
            doc.setAiExtractedJson(outcome.extractedJson());
            doc.setAiModelUsed(outcome.modelUsed());
            doc.setAiAnalyzedAt(now);
            doc.setProcessingStatus(DocumentProcessingStatus.AI_REVIEW_PENDING);
            MedicalDocument saved = documentRepository.save(doc);

            auditService.record(currentUserId, doc.getId(), VaultAuditAction.AI_ANALYZE_SUCCESS, "SUCCESS",
                    "model=" + outcome.modelUsed());
            return new AiAnalysisResponse(
                    DocumentProcessingStatus.AI_REVIEW_PENDING,
                    true,
                    outcome.message(),
                    GeminiDocumentAnalysisService.MEDICAL_DISCLAIMER,
                    outcome.modelUsed(),
                    now,
                    MedicalDocumentResponse.from(saved)
            );
        }

        doc.setProcessingStatus(DocumentProcessingStatus.AI_FAILED);
        doc.setAiModelUsed(outcome.modelUsed());
        MedicalDocument saved = documentRepository.save(doc);
        auditService.record(currentUserId, doc.getId(), VaultAuditAction.AI_ANALYZE_FAILED, "FAILED",
                "analysis_failed");
        return new AiAnalysisResponse(
                DocumentProcessingStatus.AI_FAILED,
                true,
                outcome.message(),
                GeminiDocumentAnalysisService.MEDICAL_DISCLAIMER,
                outcome.modelUsed(),
                now,
                MedicalDocumentResponse.from(saved)
        );
    }

    @Transactional
    public MedicalDocumentResponse confirmAiExtraction(
            Long currentUserId,
            Long documentId,
            ConfirmAiExtractionRequest request
    ) {
        MedicalDocument doc = findOwnedDocument(currentUserId, documentId);

        // Validate that reviewed structured payload is well-formed JSON object
        try {
            JsonNode parsed = jsonMapper.readTree(request.verifiedExtractedJson());
            if (!parsed.isObject()) {
                throw new BadRequestException("Verified structured information must be a valid JSON object.");
            }
            doc.setVerifiedExtractedJson(jsonMapper.writeValueAsString(parsed));
        } catch (BadRequestException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BadRequestException("Verified structured information is not valid JSON.");
        }

        if (StringUtils.hasText(request.confirmedSummary())) {
            doc.setAiSummary(request.confirmedSummary().trim());
        }
        if (Boolean.TRUE.equals(request.applyMetadataToRecord())) {
            if (request.category() != null) {
                doc.setCategory(request.category());
            }
            if (StringUtils.hasText(request.doctorName())) {
                doc.setDoctorName(request.doctorName().trim());
            }
            if (StringUtils.hasText(request.facilityName())) {
                doc.setFacilityName(request.facilityName().trim());
            }
            if (request.documentDate() != null) {
                doc.setDocumentDate(request.documentDate());
            }
            if (StringUtils.hasText(request.diagnosis())) {
                doc.setDiagnosis(request.diagnosis().trim());
            }
        }

        doc.setProcessingStatus(DocumentProcessingStatus.VERIFIED);
        doc.setUserVerifiedAt(Instant.now());
        MedicalDocument saved = documentRepository.save(doc);
        auditService.record(currentUserId, doc.getId(), VaultAuditAction.AI_CONFIRM_VERIFIED, "SUCCESS",
                "user_verified");
        return MedicalDocumentResponse.from(saved);
    }

    private MedicalDocument findOwnedDocument(Long currentUserId, Long documentId) {
        return documentRepository.findByIdAndUserId(documentId, currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Medical document not found"));
    }

    private FamilyMember resolveOwnedFamilyMember(Long currentUserId, Long familyMemberId) {
        if (familyMemberId == null) {
            return null;
        }
        return familyMemberRepository.findByIdAndUserIdAndActiveTrue(familyMemberId, currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Family member not found"));
    }

    private List<MedicalDocument> loadScopedDocuments(Long currentUserId, String familyMemberScope) {
        if (!StringUtils.hasText(familyMemberScope) || "all".equalsIgnoreCase(familyMemberScope.trim())) {
            return documentRepository.findAllByUserIdOrderByDocumentDateDescCreatedAtDesc(currentUserId);
        }
        if ("self".equalsIgnoreCase(familyMemberScope.trim())) {
            return documentRepository.findAllByUserIdAndFamilyMemberIsNullOrderByDocumentDateDescCreatedAtDesc(currentUserId);
        }
        long memberId;
        try {
            memberId = Long.parseLong(familyMemberScope.trim());
        } catch (NumberFormatException ex) {
            throw new BadRequestException("Invalid family member filter.");
        }
        resolveOwnedFamilyMember(currentUserId, memberId);
        return documentRepository.findAllByUserIdAndFamilyMemberIdOrderByDocumentDateDescCreatedAtDesc(
                currentUserId,
                memberId
        );
    }

    private List<DocumentCategory> categoriesForGroup(String group) {
        return switch (group) {
            case "PRESCRIPTION", "PRESCRIPTIONS" -> PRESCRIPTION_CATEGORIES;
            case "LAB", "LABS" -> LAB_CATEGORIES;
            case "IMAGING" -> IMAGING_CATEGORIES;
            case "HOSPITAL" -> HOSPITAL_CATEGORIES;
            case "OTHER" -> List.of(
                    DocumentCategory.VACCINATION_RECORD,
                    DocumentCategory.MEDICAL_INSURANCE_DOCUMENT,
                    DocumentCategory.ALLERGY_MEDICAL_HISTORY,
                    DocumentCategory.OTHER
            );
            default -> List.of();
        };
    }

    private Sort buildSort(String sortParam) {
        String key = sortParam == null ? "newest" : sortParam.trim();
        return switch (key) {
            case "oldest" -> Sort.by(Sort.Order.asc("createdAt"));
            case "docDateDesc" -> Sort.by(Sort.Order.desc("documentDate"), Sort.Order.desc("createdAt"));
            case "docDateAsc" -> Sort.by(Sort.Order.asc("documentDate"), Sort.Order.asc("createdAt"));
            case "titleAsc" -> Sort.by(Sort.Order.asc("title").ignoreCase());
            default -> Sort.by(Sort.Order.desc("createdAt"));
        };
    }

    private LocalDate effectiveDate(MedicalDocument doc) {
        if (doc.getDocumentDate() != null) {
            return doc.getDocumentDate();
        }
        if (doc.getCreatedAt() != null) {
            return doc.getCreatedAt().atOffset(ZoneOffset.UTC).toLocalDate();
        }
        return LocalDate.now();
    }

    private String resolveTitle(String provided, String fallbackFilename) {
        if (StringUtils.hasText(provided)) {
            String t = provided.trim();
            if (t.length() < 2) {
                throw new BadRequestException("Document title must be at least 2 characters.");
            }
            return t.length() > 200 ? t.substring(0, 200) : t;
        }
        int dot = fallbackFilename.lastIndexOf('.');
        String base = dot > 0 ? fallbackFilename.substring(0, dot) : fallbackFilename;
        base = base.replaceAll("[_-]+", " ").trim();
        if (base.length() < 2) {
            base = "Medical Document";
        }
        return base.length() > 200 ? base.substring(0, 200) : base;
    }

    private String trimToNull(String value, int maxLen) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }

    private String normalizeTags(String rawTags) {
        if (!StringUtils.hasText(rawTags)) {
            return null;
        }
        String normalized = Arrays.stream(rawTags.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.joining(", "));
        if (normalized.isEmpty()) {
            return null;
        }
        return normalized.length() > 500 ? normalized.substring(0, 500) : normalized;
    }

    private void safeDeleteStoredFile(String storageKey) {
        try {
            fileStorageService.delete(storageKey);
        } catch (Exception ex) {
            log.warn("Failed to roll back stored file key after DB error");
        }
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode child = node.path(field);
        if (child.isString() && StringUtils.hasText(child.asString())) {
            return child.asString().trim();
        }
        return null;
    }

    private Double extractNumeric(JsonNode item) {
        JsonNode numNode = item.path("numericValue");
        if (numNode.isNumber()) {
            return numNode.asDouble();
        }
        String raw = textOrNull(item, "value");
        if (raw == null) {
            return null;
        }
        try {
            String cleaned = raw.replaceAll("[^0-9.-]", "");
            return cleaned.isEmpty() ? null : Double.parseDouble(cleaned);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String normalizeMetricKey(String value) {
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    public record LoadedDocument(
            Resource resource,
            String filename,
            String contentType,
            long fileSizeBytes
    ) {
    }
}
