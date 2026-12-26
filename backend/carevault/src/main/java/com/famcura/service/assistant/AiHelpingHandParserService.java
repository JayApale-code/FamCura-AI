package com.famcura.service.assistant;

import com.famcura.config.AppProperties;
import com.famcura.dto.assistant.AiAssistantDtos;
import com.famcura.dto.assistant.AiAssistantDtos.MemberOption;
import com.famcura.dto.assistant.AiAssistantDtos.ParseRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ParseResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Natural-language understanding engine for AI Helping Hand.
 *
 * Uses Google Gemini when configured (sending ONLY minimal family names/relationships
 * for matching—never medical histories, emails, phone numbers, or notes).
 * Falls back cleanly to deterministic multi-turn rule-based extraction when
 * Gemini is unconfigured or unreachable.
 *
 * Strict honesty rules:
 * - Never invents dosages, strengths, durations, meal instructions, DOBs, or contacts.
 * - Always asks clear follow-up questions for missing required fields.
 * - Retains pending task fields across multi-turn follow-up messages.
 */
@Slf4j
@Service
public class AiHelpingHandParserService {

    private final AppProperties appProperties;
    private final JsonMapper jsonMapper;
    private final RestClient restClient;
    private final AiAssistantActionService actionService;

    private static final Map<String, Integer> MONTHS = Map.ofEntries(
            Map.entry("jan", 1), Map.entry("january", 1),
            Map.entry("feb", 2), Map.entry("february", 2),
            Map.entry("mar", 3), Map.entry("march", 3),
            Map.entry("apr", 4), Map.entry("april", 4),
            Map.entry("may", 5),
            Map.entry("jun", 6), Map.entry("june", 6),
            Map.entry("jul", 7), Map.entry("july", 7),
            Map.entry("aug", 8), Map.entry("august", 8),
            Map.entry("sep", 9), Map.entry("sept", 9), Map.entry("september", 9),
            Map.entry("oct", 10), Map.entry("october", 10),
            Map.entry("nov", 11), Map.entry("november", 11),
            Map.entry("dec", 12), Map.entry("december", 12)
    );

    public AiHelpingHandParserService(
            AppProperties appProperties,
            JsonMapper jsonMapper,
            AiAssistantActionService actionService
    ) {
        this.appProperties = appProperties;
        this.jsonMapper = jsonMapper;
        this.actionService = actionService;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(12));
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isGeminiConfigured() {
        String key = appProperties.getGemini().getApiKey();
        if (!StringUtils.hasText(key)) return false;
        String trimmed = key.trim();
        return !trimmed.equalsIgnoreCase("unused")
                && !trimmed.equalsIgnoreCase("placeholder")
                && !trimmed.startsWith("YOUR_");
    }

    public ParseResponse parse(Long userId, ParseRequest request) {
        List<MemberOption> members = actionService.listAuthorizedMembers(userId);
        ZoneId zone = resolveZone(request.timezone());
        LocalDate today = LocalDate.now(zone);

        // Start with any pending multi-turn fields
        String pendingAction = normalizeAction(request.pendingAction());
        Map<String, Object> mergedFields = new LinkedHashMap<>();
        if (request.pendingFields() != null) {
            request.pendingFields().forEach((k, v) -> {
                if (v != null && !(v instanceof String s && s.isBlank())) {
                    mergedFields.put(k, v);
                }
            });
        }

        // First try Gemini if configured
        if (isGeminiConfigured()) {
            ParseResponse geminiResult = tryParseWithGemini(request.message(), today, zone, pendingAction, mergedFields, members);
            if (geminiResult != null) {
                return finalizeResponse(geminiResult.action(), geminiResult.fields(), members, zone, true, "GEMINI");
            }
        }

        // Deterministic rule-based extraction (always works offline and during tests)
        String action = detectAction(request.message(), pendingAction);
        if (action == null) {
            return new ParseResponse(
                    false,
                    "RULE_BASED",
                    null,
                    null,
                    false,
                    "I can help with three things only: adding a **family member**, scheduling an **appointment**, or adding a **medication**. Try saying something like \"Add my sister named Priya\" or \"Schedule an appointment for my father tomorrow at 10 AM.\"",
                    Map.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    members
            );
        }

        switch (action) {
            case AiAssistantDtos.ACTION_FAMILY_CREATE -> extractFamilyFields(request.message(), mergedFields);
            case AiAssistantDtos.ACTION_APPOINTMENT_CREATE -> extractAppointmentFields(request.message(), mergedFields, today, zone, members);
            case AiAssistantDtos.ACTION_MEDICATION_CREATE -> extractMedicationFields(request.message(), mergedFields, today, zone, members);
            default -> {}
        }

        return finalizeResponse(action, mergedFields, members, zone, false, "RULE_BASED");
    }

    private ParseResponse tryParseWithGemini(
            String message,
            LocalDate today,
            ZoneId zone,
            String pendingAction,
            Map<String, Object> existingFields,
            List<MemberOption> members
    ) {
        try {
            // Minimal privacy-safe member directory: id, first/full name, relationship only.
            List<Map<String, Object>> safeMembers = members.stream()
                    .map(m -> Map.<String, Object>of(
                            "id", m.id(),
                            "fullName", m.fullName(),
                            "relationship", m.relationship()
                    ))
                    .toList();

            String prompt = """
                    You are FamCura AI Helping Hand, a STRICTLY scoped data-entry assistant.
                    ALLOWED ACTIONS ONLY:
                    - "family_member.create"
                    - "appointment.create"
                    - "medication.create"
                    If the user asks for anything else (vault, metrics, summary, chat, delete, update, medical advice), return "action": null.

                    STRICT RULES:
                    - Retain existing fields from pendingFields and merge new info from userMessage.
                    - NEVER invent dosage, strength, duration, mealInstruction, dateOfBirth, phoneNumber, email, or prescription details.
                    - Resolve relative dates (today, tomorrow, next Monday) using today=%s timezone=%s.
                    - Match patient to familyMembers ONLY when unambiguous.

                    familyMembers: %s
                    pendingAction: %s
                    pendingFields: %s
                    userMessage: %s

                    Return ONLY valid JSON (no markdown fences):
                    {
                      "action": "family_member.create" | "appointment.create" | "medication.create" | null,
                      "fields": { }
                    }
                    """.formatted(
                    today,
                    zone.getId(),
                    jsonMapper.writeValueAsString(safeMembers),
                    pendingAction == null ? "null" : pendingAction,
                    jsonMapper.writeValueAsString(existingFields),
                    message
            );

            String model = StringUtils.hasText(appProperties.getGemini().getModel())
                    ? appProperties.getGemini().getModel().trim()
                    : "gemini-2.5-flash";
            String baseUrl = StringUtils.hasText(appProperties.getGemini().getBaseUrl())
                    ? appProperties.getGemini().getBaseUrl().trim().replaceAll("/+$", "")
                    : "https://generativelanguage.googleapis.com/v1beta";

            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                    "generationConfig", Map.of("temperature", 0.1, "responseMimeType", "application/json")
            );

            String raw = restClient.post()
                    .uri(baseUrl + "/models/" + model + ":generateContent?key=" + appProperties.getGemini().getApiKey().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            if (!StringUtils.hasText(raw)) return null;
            JsonNode root = jsonMapper.readTree(raw);
            JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
            if (textNode.isMissingNode() || !StringUtils.hasText(textNode.asText())) return null;

            String cleaned = textNode.asText().trim()
                    .replaceFirst("^```(?:json)?\\s*", "")
                    .replaceFirst("\\s*```$", "");
            JsonNode parsed = jsonMapper.readTree(cleaned);
            String action = parsed.path("action").isNull() ? null : normalizeAction(parsed.path("action").asText(null));
            if (action == null) return null;

            Map<String, Object> merged = new LinkedHashMap<>(existingFields);
            JsonNode fieldsNode = parsed.path("fields");
            if (fieldsNode.isObject()) {
                fieldsNode.properties().forEach(entry -> {
                    JsonNode val = entry.getValue();
                    if (!val.isNull()) {
                        if (val.isBoolean()) merged.put(entry.getKey(), val.booleanValue());
                        else if (val.isNumber()) merged.put(entry.getKey(), val.numberValue());
                        else if (val.isTextual() && StringUtils.hasText(val.asText())) merged.put(entry.getKey(), val.asText().trim());
                        else merged.put(entry.getKey(), jsonMapper.convertValue(val, Object.class));
                    }
                });
            }
            return new ParseResponse(true, "GEMINI", action, moduleName(action), false, "", merged, List.of(), List.of(), List.of(), members);
        } catch (Exception ex) {
            log.warn("Gemini parsing unavailable, falling back to deterministic parser: {}", ex.getMessage());
            return null;
        }
    }

    private ParseResponse finalizeResponse(
            String action,
            Map<String, Object> fields,
            List<MemberOption> members,
            ZoneId zone,
            boolean aiUsed,
            String mode
    ) {
        List<String> missing = new ArrayList<>();
        List<String> uncertain = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        String prompt;

        if (AiAssistantDtos.ACTION_FAMILY_CREATE.equals(action)) {
            if (!hasText(fields.get("fullName"))) missing.add("fullName");
            if (!hasText(fields.get("relationship"))) missing.add("relationship");

            // Duplicate check
            if (hasText(fields.get("fullName"))) {
                String candidateName = String.valueOf(fields.get("fullName")).trim().toLowerCase(Locale.ROOT);
                boolean dup = members.stream().anyMatch(m -> m.fullName().trim().toLowerCase(Locale.ROOT).equals(candidateName));
                if (dup) {
                    warnings.add("A family member named \"" + fields.get("fullName") + "\" already exists in your circle. Please verify before saving.");
                }
            }
            prompt = missing.isEmpty()
                    ? "I prepared the family member profile for **" + fields.get("fullName") + "**. Please review the preview and click **Confirm & Save**."
                    : "Got it! Please provide the missing details to finish this family member profile: " + String.join(", ", friendlyLabels(missing)) + ".";
        } else if (AiAssistantDtos.ACTION_APPOINTMENT_CREATE.equals(action)) {
            fields.putIfAbsent("timezone", zone.getId());
            fields.putIfAbsent("durationMinutes", 30);
            fields.putIfAbsent("reminderEnabled", true);
            warnings.add("This creates an appointment record inside FamCura only. It does not book externally with the hospital or clinic.");

            if (!hasText(fields.get("appointmentType"))) missing.add("appointmentType");
            if (!hasText(fields.get("appointmentDate"))) missing.add("appointmentDate");
            if (!hasText(fields.get("appointmentTime"))) missing.add("appointmentTime");
            if (!hasText(fields.get("title"))) {
                if (hasText(fields.get("specialty"))) {
                    fields.put("title", fields.get("specialty") + " Consultation");
                } else if (hasText(fields.get("doctorName"))) {
                    fields.put("title", "Visit with " + fields.get("doctorName"));
                } else if (hasText(fields.get("appointmentType"))) {
                    fields.put("title", humanizeEnum(String.valueOf(fields.get("appointmentType"))));
                } else {
                    missing.add("title");
                }
            }
            if (Boolean.TRUE.equals(fields.get("ambiguousMember"))) {
                uncertain.add("familyMemberId");
                missing.add("familyMemberId");
            }
            prompt = missing.isEmpty()
                    ? "I prepared the appointment preview for **" + fields.get("appointmentDate") + " at " + fields.get("appointmentTime") + "**. Review all fields and click **Confirm & Save**."
                    : "I saved what you shared so far. Please provide: " + String.join(", ", friendlyLabels(missing)) + ".";
        } else {
            // medication.create
            fields.putIfAbsent("timezone", zone.getId());
            fields.putIfAbsent("ongoing", false);
            warnings.add("Verify dosage, strength, frequency, and meal instructions against your doctor's prescription before saving.");

            if (!hasText(fields.get("name"))) missing.add("name");
            if (!hasText(fields.get("form"))) missing.add("form");
            if (!hasText(fields.get("frequencyType"))) missing.add("frequencyType");
            if (!hasText(fields.get("mealInstruction"))) missing.add("mealInstruction");
            if (!hasText(fields.get("startDate"))) missing.add("startDate");
            if (fields.get("scheduleTimes") == null || (fields.get("scheduleTimes") instanceof List<?> l && l.isEmpty())) {
                missing.add("scheduleTimes");
            }
            if (Boolean.TRUE.equals(fields.get("ambiguousMember"))) {
                uncertain.add("familyMemberId");
                missing.add("familyMemberId");
            }
            prompt = missing.isEmpty()
                    ? "I prepared the medication preview for **" + fields.get("name") + "**. Please confirm the dosage, schedule, and reminders before saving."
                    : "I captured those details. Because I never guess medical instructions, please provide: " + String.join(", ", friendlyLabels(missing)) + ".";
        }

        return new ParseResponse(
                aiUsed,
                mode,
                action,
                moduleName(action),
                missing.isEmpty(),
                prompt,
                fields,
                missing,
                uncertain,
                warnings,
                members
        );
    }

    // ---------------- Deterministic Rule-Based Extractors ----------------

    private String detectAction(String raw, String pendingAction) {
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.matches(".*\\b(appointment|book|schedule|visit|doctor|cardiologist|dentist|dental|checkup|eye care|lab test)\\b.*")) {
            return AiAssistantDtos.ACTION_APPOINTMENT_CREATE;
        }
        if (lower.matches(".*\\b(medicine|medication|tablet|capsule|syrup|inhaler|drops|injection|mg|dose|daily|twice|thrice)\\b.*")) {
            return AiAssistantDtos.ACTION_MEDICATION_CREATE;
        }
        if (lower.matches(".*\\b(family member|add my|brother|sister|father|mother|mom|dad|wife|husband|spouse|son|daughter|born on)\\b.*")
                && !lower.contains("appointment") && !lower.contains("medicine") && !lower.contains("medication")) {
            return AiAssistantDtos.ACTION_FAMILY_CREATE;
        }
        return pendingAction;
    }

    private void extractFamilyFields(String raw, Map<String, Object> fields) {
        String lower = raw.toLowerCase(Locale.ROOT);

        if (lower.contains("father") || lower.contains("dad")) fields.put("relationship", "FATHER");
        else if (lower.contains("mother") || lower.contains("mom")) fields.put("relationship", "MOTHER");
        else if (lower.contains("wife") || lower.contains("husband") || lower.contains("spouse")) fields.put("relationship", "SPOUSE");
        else if (lower.contains("son")) fields.put("relationship", "SON");
        else if (lower.contains("daughter")) fields.put("relationship", "DAUGHTER");
        else if (lower.contains("myself") || lower.contains("self")) fields.put("relationship", "SELF");
        else if (lower.contains("sister")) {
            fields.put("relationship", "OTHER");
            fields.putIfAbsent("notes", "Relationship: Sister");
            fields.putIfAbsent("gender", "FEMALE");
        } else if (lower.contains("brother")) {
            fields.put("relationship", "OTHER");
            fields.putIfAbsent("notes", "Relationship: Brother");
            fields.putIfAbsent("gender", "MALE");
        }

        if (lower.contains("female") || lower.contains("mother") || lower.contains("mom") || lower.contains("daughter") || lower.contains("wife") || lower.contains("sister")) {
            fields.putIfAbsent("gender", "FEMALE");
        } else if (lower.contains("male") || lower.contains("father") || lower.contains("dad") || lower.contains("son") || lower.contains("husband") || lower.contains("brother")) {
            fields.putIfAbsent("gender", "MALE");
        }

        // Name extraction
        Matcher named = Pattern.compile("(?:named|called)\\s+([A-Z][a-zA-Z]+(?:\\s+[A-Z][a-zA-Z]+)?)", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (named.find()) {
            fields.put("fullName", titleCase(named.group(1)));
        } else {
            Matcher afterRel = Pattern.compile("(?:father|mother|brother|sister|wife|husband|spouse|son|daughter|member)\\s+([A-Z][a-zA-Z]+(?:\\s+[A-Z][a-zA-Z]+)?)(?:\\s*,|\\s+born|\\s+dob|$)", Pattern.CASE_INSENSITIVE).matcher(raw);
            if (afterRel.find()) {
                String candidate = afterRel.group(1).trim();
                if (!candidate.toLowerCase(Locale.ROOT).matches("named|called|born|with|for")) {
                    fields.put("fullName", titleCase(candidate));
                }
            }
        }

        // Date of birth
        LocalDate dob = extractExplicitDate(raw);
        if (dob != null) {
            fields.put("dateOfBirth", dob.toString());
        }

        // Blood group
        Matcher bg = Pattern.compile("\\b(AB|A|B|O)\\s*([+-])\\b", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (bg.find()) {
            String code = bg.group(1).toUpperCase(Locale.ROOT) + (bg.group(2).equals("+") ? "_POSITIVE" : "_NEGATIVE");
            fields.put("bloodGroup", code);
        }

        // Email / phone
        Matcher email = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.-]+").matcher(raw);
        if (email.find()) fields.put("email", email.group().toLowerCase(Locale.ROOT));

        Matcher phone = Pattern.compile("(?:\\+?\\d[\\d\\s-]{7,14}\\d)").matcher(raw);
        if (phone.find()) fields.put("phoneNumber", phone.group().trim());
    }

    private void extractAppointmentFields(String raw, Map<String, Object> fields, LocalDate today, ZoneId zone, List<MemberOption> members) {
        String lower = raw.toLowerCase(Locale.ROOT);
        matchMember(raw, members, fields);

        // Appointment type
        if (lower.contains("dental") || lower.contains("dentist")) fields.put("appointmentType", "DENTAL");
        else if (lower.contains("eye")) fields.put("appointmentType", "EYE_CARE");
        else if (lower.contains("lab") || lower.contains("blood test")) fields.put("appointmentType", "LAB_TEST");
        else if (lower.contains("vaccin")) fields.put("appointmentType", "VACCINATION");
        else if (lower.contains("follow up") || lower.contains("follow-up")) fields.put("appointmentType", "FOLLOW_UP");
        else if (lower.contains("checkup") || lower.contains("check-up")) fields.put("appointmentType", "CHECKUP");
        else if (lower.contains("scan") || lower.contains("imaging") || lower.contains("x-ray") || lower.contains("mri")) fields.put("appointmentType", "IMAGING");
        else if (lower.contains("emergency") || lower.contains("urgent")) fields.put("appointmentType", "EMERGENCY");
        else if (lower.contains("physio") || lower.contains("therapy")) fields.put("appointmentType", "THERAPY");
        else if (lower.contains("doctor") || lower.contains("consult") || lower.contains("cardiologist") || lower.contains("dermatologist")) {
            fields.putIfAbsent("appointmentType", "CONSULTATION");
        }

        // Specialty
        Matcher spec = Pattern.compile("\\b(cardiologist|dermatologist|neurologist|pediatrician|orthopedic|gynecologist|dentist|ent|physician|ophthalmologist)\\b", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (spec.find()) fields.put("specialty", titleCase(spec.group(1)));

        // Doctor name
        Matcher doc = Pattern.compile("\\bDr\\.?\\s+([A-Z][a-zA-Z]+(?:\\s+[A-Z][a-zA-Z]+)?)", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (doc.find()) fields.put("doctorName", "Dr. " + titleCase(doc.group(1)));

        // Relative or explicit date
        LocalDate date = extractRelativeOrExplicitDate(raw, today);
        if (date != null) fields.put("appointmentDate", date.toString());

        // Time
        LocalTime time = extractTime(raw);
        if (time != null) fields.put("appointmentTime", time.format(DateTimeFormatter.ofPattern("HH:mm")));
    }

    private void extractMedicationFields(String raw, Map<String, Object> fields, LocalDate today, ZoneId zone, List<MemberOption> members) {
        String lower = raw.toLowerCase(Locale.ROOT);
        matchMember(raw, members, fields);

        // Form
        if (lower.contains("tablet")) fields.put("form", "TABLET");
        else if (lower.contains("capsule")) fields.put("form", "CAPSULE");
        else if (lower.contains("syrup")) fields.put("form", "SYRUP");
        else if (lower.contains("inhaler")) fields.put("form", "INHALER");
        else if (lower.contains("drop")) fields.put("form", "DROPS");
        else if (lower.contains("cream")) fields.put("form", "CREAM");
        else if (lower.contains("injection")) fields.put("form", "INJECTION");
        else if (lower.contains("powder") || lower.contains("sachet")) fields.put("form", "POWDER");

        // Strength (only if explicitly stated)
        Matcher strength = Pattern.compile("\\b(\\d+(?:\\.\\d+)?\\s*(?:mg|mcg|g|ml|iu))\\b", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (strength.find()) fields.put("strength", strength.group(1).replaceAll("\\s+", " ").trim());

        // Frequency
        if (lower.contains("four times") || lower.contains("4 times")) fields.put("frequencyType", "FOUR_TIMES_DAILY");
        else if (lower.contains("three times") || lower.contains("thrice") || lower.contains("3 times")) fields.put("frequencyType", "THREE_TIMES_DAILY");
        else if (lower.contains("twice") || lower.contains("two times") || lower.contains("2 times")) fields.put("frequencyType", "TWICE_DAILY");
        else if (lower.contains("once daily") || lower.contains("once a day")) fields.put("frequencyType", "ONCE_DAILY");

        // Meal instruction (only if explicitly stated)
        if (lower.contains("after food") || lower.contains("after meal")) fields.put("mealInstruction", "AFTER_FOOD");
        else if (lower.contains("before food") || lower.contains("before meal")) fields.put("mealInstruction", "BEFORE_FOOD");
        else if (lower.contains("with food") || lower.contains("with meal")) fields.put("mealInstruction", "WITH_FOOD");
        else if (lower.contains("empty stomach")) fields.put("mealInstruction", "EMPTY_STOMACH");

        // Medicine name pattern
        Matcher medName = Pattern.compile("(?:add|medicine|medication|called|named)\\s+(?:a\\s+)?(?:medicine\\s+)?([A-Z][a-zA-Z0-9-]{2,40})", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (medName.find()) {
            String candidate = medName.group(1);
            if (!candidate.toLowerCase(Locale.ROOT).matches("for|my|twice|once|three|after|before|tablet|capsule|medicine|medication")) {
                fields.putIfAbsent("name", titleCase(candidate));
            }
        }

        LocalDate date = extractRelativeOrExplicitDate(raw, today);
        if (date != null) fields.put("startDate", date.toString());

        LocalTime time = extractTime(raw);
        if (time != null) {
            List<String> times = new ArrayList<>();
            times.add(time.format(DateTimeFormatter.ofPattern("HH:mm")));
            fields.put("scheduleTimes", times);
        }
    }

    private void matchMember(String raw, List<MemberOption> members, Map<String, Object> fields) {
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("myself") || lower.contains("for me")) {
            fields.remove("familyMemberId");
            fields.put("patientName", "Myself (Account Owner)");
            fields.remove("ambiguousMember");
            return;
        }
        List<MemberOption> matches = members.stream()
                .filter(m -> lower.contains(m.fullName().toLowerCase(Locale.ROOT))
                        || lower.contains(m.fullName().split("\\s+")[0].toLowerCase(Locale.ROOT)))
                .toList();

        if (matches.size() == 1) {
            fields.put("familyMemberId", matches.get(0).id());
            fields.put("patientName", matches.get(0).fullName());
            fields.remove("ambiguousMember");
        } else if (matches.size() > 1) {
            fields.put("ambiguousMember", true);
        } else {
            // Try matching by relationship keyword
            for (String rel : List.of("FATHER", "MOTHER", "SPOUSE", "SON", "DAUGHTER")) {
                if (lower.contains(rel.toLowerCase(Locale.ROOT))) {
                    List<MemberOption> relMatches = members.stream()
                            .filter(m -> rel.equalsIgnoreCase(m.relationship()))
                            .toList();
                    if (relMatches.size() == 1) {
                        fields.put("familyMemberId", relMatches.get(0).id());
                        fields.put("patientName", relMatches.get(0).fullName());
                        fields.remove("ambiguousMember");
                        return;
                    } else if (relMatches.size() > 1) {
                        fields.put("ambiguousMember", true);
                        return;
                    }
                }
            }
        }
    }

    private LocalDate extractRelativeOrExplicitDate(String raw, LocalDate today) {
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("day after tomorrow")) return today.plusDays(2);
        if (lower.contains("tomorrow")) return today.plusDays(1);
        if (lower.contains("today")) return today;

        for (DayOfWeek dow : DayOfWeek.values()) {
            String dayName = dow.name().toLowerCase(Locale.ROOT);
            if (lower.contains("next " + dayName)) {
                return today.with(TemporalAdjusters.next(dow));
            }
        }
        return extractExplicitDate(raw);
    }

    private LocalDate extractExplicitDate(String raw) {
        Matcher iso = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b").matcher(raw);
        if (iso.find()) {
            try { return LocalDate.parse(iso.group(1)); } catch (DateTimeParseException ignored) {}
        }
        Matcher dmy = Pattern.compile("\\b(\\d{1,2})\\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\s+(\\d{4})\\b", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (dmy.find()) {
            Integer month = MONTHS.get(dmy.group(2).toLowerCase(Locale.ROOT));
            if (month != null) {
                try {
                    return LocalDate.of(Integer.parseInt(dmy.group(3)), month, Integer.parseInt(dmy.group(1)));
                } catch (Exception ignored) {}
            }
        }
        return null;
    }

    private LocalTime extractTime(String raw) {
        Matcher ampm = Pattern.compile("\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)\\b", Pattern.CASE_INSENSITIVE).matcher(raw);
        if (ampm.find()) {
            int hour = Integer.parseInt(ampm.group(1));
            int minute = ampm.group(2) != null ? Integer.parseInt(ampm.group(2)) : 0;
            String meridiem = ampm.group(3).toLowerCase(Locale.ROOT);
            if (meridiem.equals("pm") && hour < 12) hour += 12;
            if (meridiem.equals("am") && hour == 12) hour = 0;
            if (hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59) {
                return LocalTime.of(hour, minute);
            }
        }
        Matcher h24 = Pattern.compile("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b").matcher(raw);
        if (h24.find()) {
            return LocalTime.of(Integer.parseInt(h24.group(1)), Integer.parseInt(h24.group(2)));
        }
        return null;
    }

    private ZoneId resolveZone(String tz) {
        if (StringUtils.hasText(tz)) {
            try { return ZoneId.of(tz.trim()); } catch (Exception ignored) {}
        }
        return ZoneId.of("Asia/Kolkata");
    }

    private String normalizeAction(String raw) {
        if (!StringUtils.hasText(raw)) return null;
        String trimmed = raw.trim();
        return AiAssistantActionService.ALLOWED_WRITE_ACTIONS.contains(trimmed) ? trimmed : null;
    }

    private String moduleName(String action) {
        if (AiAssistantDtos.ACTION_FAMILY_CREATE.equals(action)) return "Family Management";
        if (AiAssistantDtos.ACTION_APPOINTMENT_CREATE.equals(action)) return "Appointments";
        if (AiAssistantDtos.ACTION_MEDICATION_CREATE.equals(action)) return "Medications";
        return null;
    }

    private boolean hasText(Object v) {
        return v != null && StringUtils.hasText(String.valueOf(v));
    }

    private List<String> friendlyLabels(List<String> keys) {
        Map<String, String> labels = Map.ofEntries(
                Map.entry("fullName", "Full Name"),
                Map.entry("relationship", "Relationship"),
                Map.entry("familyMemberId", "Patient / Family Member"),
                Map.entry("title", "Appointment Title"),
                Map.entry("appointmentType", "Appointment Type"),
                Map.entry("appointmentDate", "Appointment Date"),
                Map.entry("appointmentTime", "Appointment Time"),
                Map.entry("name", "Medicine Name"),
                Map.entry("form", "Medicine Form"),
                Map.entry("frequencyType", "Frequency"),
                Map.entry("mealInstruction", "Meal Instruction"),
                Map.entry("startDate", "Start Date"),
                Map.entry("scheduleTimes", "Administration Time(s)")
        );
        return keys.stream().map(k -> labels.getOrDefault(k, k)).toList();
    }

    private String titleCase(String s) {
        if (!StringUtils.hasText(s)) return s;
        String[] parts = s.trim().split("\\s+");
        StringBuilder out = new StringBuilder();
        for (String p : parts) {
            if (!out.isEmpty()) out.append(' ');
            out.append(Character.toUpperCase(p.charAt(0)))
                    .append(p.substring(1).toLowerCase(Locale.ROOT));
        }
        return out.toString();
    }

    private String humanizeEnum(String val) {
        return titleCase(val.replace('_', ' '));
    }
}
