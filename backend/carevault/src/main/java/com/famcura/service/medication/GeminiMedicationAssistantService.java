package com.famcura.service.medication;

import com.famcura.config.AppProperties;
import com.famcura.dto.medication.MedicationOverviewDtos.AiAssistantResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Optional Gemini AI Medication Assistant.
 *
 * Strict safety rules:
 * - Never fakes responses when Gemini is unconfigured.
 * - Never prescribes, recommends starting/stopping, or changes dosages/frequencies.
 * - Never makes unsupported drug-interaction, allergy, or contraindication claims.
 * - Every response carries an explicit AI-generated disclaimer and interaction verification notice.
 */
@Slf4j
@Service
public class GeminiMedicationAssistantService {

    public static final String MEDICATION_AI_DISCLAIMER =
            "AI-generated information only — NOT medical advice, a prescription, or a substitute for your doctor "
                    + "or pharmacist. Never start, stop, or change a medication or dosage based on AI output.";

    public static final String INTERACTION_NOTICE =
            "Drug interactions, allergy safety, and contraindications cannot be automatically verified because no "
                    + "maintained clinical drug-interaction database is connected. Please verify with your doctor or pharmacist.";

    private final AppProperties appProperties;
    private final JsonMapper jsonMapper;
    private final RestClient restClient;

    public GeminiMedicationAssistantService(AppProperties appProperties, JsonMapper jsonMapper) {
        this.appProperties = appProperties;
        this.jsonMapper = jsonMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(15));
        factory.setReadTimeout(Duration.ofSeconds(45));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isConfigured() {
        String key = appProperties.getGemini().getApiKey();
        if (!StringUtils.hasText(key)) return false;
        String trimmed = key.trim();
        return !trimmed.equalsIgnoreCase("unused")
                && !trimmed.equalsIgnoreCase("placeholder")
                && !trimmed.startsWith("YOUR_");
    }

    public AiAssistantResponse assist(String medicationContext, String question, String rawPrescriptionText) {
        if (!isConfigured()) {
            return new AiAssistantResponse(
                    false,
                    "AI_UNAVAILABLE",
                    "The AI Medication Assistant is not currently configured on this server. "
                            + "You can still manage all medications, schedules, reminders, inventory, and history safely.",
                    List.of(),
                    List.of(),
                    List.of(),
                    INTERACTION_NOTICE,
                    null,
                    MEDICATION_AI_DISCLAIMER
            );
        }

        String prompt = """
                You are a cautious, educational medication information helper inside FamCura AI.
                Answer ONLY using plain-language explanations of terminology, prescription instructions already provided,
                organizing missing details, and preparing questions for the user's doctor or pharmacist.

                STRICT SAFETY RULES (NEVER BREAK):
                - NEVER prescribe medicines.
                - NEVER recommend starting or stopping any medication.
                - NEVER recommend changing dosage or frequency.
                - NEVER invent ingredients, side effects, or medical facts.
                - NEVER claim two medicines are safe or unsafe together; always state interaction/allergy verification requires a qualified clinician or verified clinical database.
                - Flag any missing or unclear prescription details in "missingOrUnclearInfo".

                Medication context (provided by user):
                %s

                Raw prescription note (if provided):
                %s

                User question:
                %s

                Return ONLY a valid JSON object (no markdown fences) with this schema:
                {
                  "answer": "Clear, calm, non-prescribing plain-language explanation.",
                  "keyTermsExplained": ["Term: plain-language meaning"],
                  "missingOrUnclearInfo": ["Missing or unclear item to confirm with doctor/pharmacist"],
                  "questionsForDoctor": ["Helpful question to ask the doctor or pharmacist"]
                }
                """.formatted(
                safe(medicationContext),
                safe(rawPrescriptionText),
                safe(question)
        );

        String model = StringUtils.hasText(appProperties.getGemini().getModel())
                ? appProperties.getGemini().getModel().trim()
                : "gemini-2.5-flash";
        String baseUrl = StringUtils.hasText(appProperties.getGemini().getBaseUrl())
                ? appProperties.getGemini().getBaseUrl().trim().replaceAll("/+$", "")
                : "https://generativelanguage.googleapis.com/v1beta";

        try {
            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                    "generationConfig", Map.of("temperature", 0.2, "responseMimeType", "application/json")
            );

            String rawResponse = restClient.post()
                    .uri(baseUrl + "/models/" + model + ":generateContent?key=" + appProperties.getGemini().getApiKey().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            JsonNode root = jsonMapper.readTree(rawResponse);
            String text = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
            String cleaned = stripFences(text);
            JsonNode parsed = jsonMapper.readTree(cleaned);

            return new AiAssistantResponse(
                    true,
                    "COMPLETED",
                    parsed.path("answer").asText("No explanation returned."),
                    readStringList(parsed.path("keyTermsExplained")),
                    readStringList(parsed.path("missingOrUnclearInfo")),
                    readStringList(parsed.path("questionsForDoctor")),
                    INTERACTION_NOTICE,
                    model,
                    MEDICATION_AI_DISCLAIMER
            );
        } catch (Exception ex) {
            log.warn("Gemini medication assistant call failed: {}", ex.getClass().getSimpleName());
            return new AiAssistantResponse(
                    false,
                    "FAILED",
                    "The AI assistant could not process this request right now. Please try again later or consult your pharmacist directly.",
                    List.of(),
                    List.of(),
                    List.of(),
                    INTERACTION_NOTICE,
                    model,
                    MEDICATION_AI_DISCLAIMER
            );
        }
    }

    private String safe(String value) {
        if (!StringUtils.hasText(value)) return "(none provided)";
        String trimmed = value.trim();
        return trimmed.length() > 2000 ? trimmed.substring(0, 2000) : trimmed;
    }

    private String stripFences(String text) {
        String t = text == null ? "" : text.trim();
        if (t.startsWith("```")) {
            int firstNewline = t.indexOf('\n');
            if (firstNewline > 0) t = t.substring(firstNewline + 1);
            int lastFence = t.lastIndexOf("```");
            if (lastFence >= 0) t = t.substring(0, lastFence);
        }
        return t.trim();
    }

    private List<String> readStringList(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                String val = item.asText("").trim();
                if (!val.isEmpty()) out.add(val);
            }
        }
        return out;
    }
}
