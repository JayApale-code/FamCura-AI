package com.famcura.service.vault;

import com.famcura.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Optional Google Gemini multimodal integration for medical document understanding.
 *
 * Safety & honesty guarantees:
 * - Never fakes, mocks, or hardcodes medical analysis when Gemini is unconfigured.
 * - Instructed strictly NOT to diagnose, prescribe, or suggest changing/stopping meds.
 * - Instructed to distinguish document facts from plain-language explanations and
 *   explicitly flag uncertainty and urgent findings (advising contacting a doctor).
 * - Never logs API keys or raw medical document contents.
 */
@Slf4j
@Service
public class GeminiDocumentAnalysisService {

    public static final String MEDICAL_DISCLAIMER =
            "AI-generated information is for educational organization only and is NOT a medical diagnosis, "
                    + "prescription, or substitute for professional medical advice. Always verify details against "
                    + "the original document and consult a qualified healthcare provider before making any medical decision.";

    private static final String EXTRACTION_PROMPT = """
            You are a careful, safety-first medical document reader inside FamCura AI.
            Analyze ONLY the attached medical document and return a single valid JSON object (no markdown fences).

            STRICT SAFETY RULES:
            - DO NOT diagnose diseases or medical conditions not explicitly written in the document.
            - DO NOT prescribe medications.
            - DO NOT recommend starting, stopping, or changing any medication or dosage.
            - DO NOT invent or guess missing fields; use null or [] when information is absent or illegible.
            - Clearly distinguish document facts from simple-language explanations.
            - Communicate uncertainty in "uncertaintyNotes" whenever handwriting, scans, units, or ranges are unclear.
            - If the document itself contains potentially urgent or critical flagged values, set "urgentCareNotice" to politely advise contacting a qualified healthcare professional promptly — never attempt diagnosis.

            Return JSON with this exact schema:
            {
              "documentType": "string or null (e.g. Blood Test Report, Prescription, MRI Report)",
              "patientName": "string or null",
              "doctorName": "string or null",
              "facilityName": "string or null",
              "documentDate": "YYYY-MM-DD or null",
              "diagnosis": "string or null (only if explicitly written in the document)",
              "summary": "Clear plain-language summary covering what the document is, key recorded facts, any values flagged by the report itself, and points to discuss with a doctor.",
              "medications": [
                {
                  "name": "string",
                  "dosage": "string or null",
                  "frequency": "string or null",
                  "duration": "string or null",
                  "notes": "string or null"
                }
              ],
              "labResults": [
                {
                  "testName": "string",
                  "value": "string (raw printed value)",
                  "numericValue": null,
                  "unit": "string or null",
                  "referenceRange": "string or null",
                  "flag": "LOW | HIGH | NORMAL | CRITICAL | UNKNOWN",
                  "simpleExplanation": "Short non-diagnostic plain-language meaning of this test"
                }
              ],
              "flaggedFindings": ["string"],
              "questionsForDoctor": ["string"],
              "uncertaintyNotes": ["string"],
              "urgentCareNotice": "string or null",
              "disclaimer": "%s"
            }
            """.formatted(MEDICAL_DISCLAIMER.replace("\"", "'"));

    private final AppProperties appProperties;
    private final JsonMapper jsonMapper;
    private final RestClient restClient;

    public GeminiDocumentAnalysisService(AppProperties appProperties, JsonMapper jsonMapper) {
        this.appProperties = appProperties;
        this.jsonMapper = jsonMapper;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(15));
        requestFactory.setReadTimeout(Duration.ofSeconds(60));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    public boolean isConfigured() {
        String key = appProperties.getGemini().getApiKey();
        if (!StringUtils.hasText(key)) {
            return false;
        }
        String trimmed = key.trim();
        return !trimmed.equalsIgnoreCase("unused")
                && !trimmed.equalsIgnoreCase("placeholder")
                && !trimmed.startsWith("YOUR_");
    }

    public AnalysisOutcome analyzeDocument(byte[] fileBytes, String mimeType) {
        if (!isConfigured()) {
            return AnalysisOutcome.unavailable(
                    "AI document analysis is not currently configured on this server. "
                            + "Your document is safely stored and you can manage its metadata manually."
            );
        }

        String model = StringUtils.hasText(appProperties.getGemini().getModel())
                ? appProperties.getGemini().getModel().trim()
                : "gemini-2.5-flash";
        String baseUrl = StringUtils.hasText(appProperties.getGemini().getBaseUrl())
                ? appProperties.getGemini().getBaseUrl().trim().replaceAll("/+$", "")
                : "https://generativelanguage.googleapis.com/v1beta";
        String endpoint = baseUrl + "/models/" + model + ":generateContent?key="
                + appProperties.getGemini().getApiKey().trim();

        Map<String, Object> requestBody = Map.of(
                "contents", List.of(Map.of(
                        "parts", List.of(
                                Map.of("text", EXTRACTION_PROMPT),
                                Map.of("inline_data", Map.of(
                                        "mime_type", mimeType,
                                        "data", Base64.getEncoder().encodeToString(fileBytes)
                                ))
                        )
                )),
                "generationConfig", Map.of(
                        "temperature", 0.1,
                        "responseMimeType", "application/json"
                )
        );

        try {
            String rawResponse = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .retrieve()
                    .body(String.class);

            if (!StringUtils.hasText(rawResponse)) {
                return AnalysisOutcome.failed(model, "AI service returned an empty response. Please try again.");
            }

            JsonNode root = jsonMapper.readTree(rawResponse);
            JsonNode textNode = root.path("candidates").path(0)
                    .path("content").path("parts").path(0).path("text");
            if (textNode.isMissingNode() || !StringUtils.hasText(textNode.asString())) {
                return AnalysisOutcome.failed(model, "AI could not extract readable information from this document.");
            }

            String cleanedJson = stripMarkdownFences(textNode.asString().trim());
            JsonNode extracted = jsonMapper.readTree(cleanedJson);
            if (!extracted.isObject()) {
                return AnalysisOutcome.failed(model, "AI returned an unexpected format. Please try again.");
            }

            String summary = extracted.path("summary").isString()
                    ? extracted.path("summary").asString().trim()
                    : null;
            String normalizedJson = jsonMapper.writeValueAsString(extracted);
            return AnalysisOutcome.success(model, summary, normalizedJson);
        } catch (Exception ex) {
            // Never log document bytes, response content, or endpoint query containing API key.
            log.warn("Gemini document analysis failed errorType={}", ex.getClass().getSimpleName());
            return AnalysisOutcome.failed(
                    model,
                    "AI analysis could not be completed right now. Please try again later or enter details manually."
            );
        }
    }

    private String stripMarkdownFences(String text) {
        String result = text;
        if (result.startsWith("```")) {
            int firstNewline = result.indexOf('\n');
            if (firstNewline > 0) {
                result = result.substring(firstNewline + 1);
            }
            if (result.endsWith("```")) {
                result = result.substring(0, result.length() - 3);
            }
        }
        return result.trim();
    }

    public record AnalysisOutcome(
            Status status,
            String modelUsed,
            String summary,
            String extractedJson,
            String message
    ) {
        public enum Status {
            SUCCESS,
            UNAVAILABLE,
            FAILED
        }

        public static AnalysisOutcome success(String model, String summary, String extractedJson) {
            return new AnalysisOutcome(Status.SUCCESS, model, summary, extractedJson,
                    "AI analysis complete. Please review, edit if needed, and confirm before saving to your verified record.");
        }

        public static AnalysisOutcome unavailable(String message) {
            return new AnalysisOutcome(Status.UNAVAILABLE, null, null, null, message);
        }

        public static AnalysisOutcome failed(String model, String message) {
            return new AnalysisOutcome(Status.FAILED, model, null, null, message);
        }
    }
}
