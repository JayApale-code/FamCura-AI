package com.famcura.service.summary;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Optional Gemini AI natural-language enhancer for contextual health summaries
 * and grounded Ask-Your-Health-Records answers.
 *
 * Strictly grounded: Gemini receives ONLY retrieved FamCura evidence records
 * and is never allowed to invent data, diagnose, prescribe, or recommend changing meds.
 */
@Slf4j
@Service
public class GeminiSummaryEnhancerService {

    private final AppProperties appProperties;
    private final JsonMapper jsonMapper;
    private final RestClient restClient;

    public GeminiSummaryEnhancerService(AppProperties appProperties, JsonMapper jsonMapper) {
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
        String t = key.trim();
        return !t.equalsIgnoreCase("unused")
                && !t.equalsIgnoreCase("placeholder")
                && !t.startsWith("YOUR_");
    }

    public String getModelName() {
        return StringUtils.hasText(appProperties.getGemini().getModel())
                ? appProperties.getGemini().getModel().trim()
                : "gemini-2.5-flash";
    }

    public EnhancedSummaryResult enhanceSummary(String summaryTypeLabel, String patientLabel, String groundedEvidenceJson) {
        if (!isConfigured()) {
            return null;
        }
        String prompt = """
                You are a cautious, medically responsible health-record summarizer inside FamCura AI.
                Write a concise, clear, calm synthesis using ONLY the provided grounded evidence JSON.

                STRICT RULES:
                - NEVER diagnose any condition.
                - NEVER prescribe medicines, change dosages, or recommend stopping treatment.
                - NEVER invent missing labs, allergies, dates, or diagnoses.
                - Explicitly note missing information and uncertainties.
                - Do not repeat the same detail multiple times.
                - Keep executiveSummary under 140 words.

                Summary Type: %s
                Patient Scope: %s

                Grounded Evidence JSON:
                %s

                Return ONLY valid JSON (no markdown fences):
                {
                  "executiveSummary": "Concise calm summary of recorded facts and key changes only.",
                  "additionalCorrelations": ["Cross-record relationship grounded strictly in the JSON"],
                  "questionsForDoctor": ["Practical question based strictly on recorded items"]
                }
                """.formatted(summaryTypeLabel, patientLabel, truncate(groundedEvidenceJson, 12000));

        JsonNode parsed = callGeminiJson(prompt);
        if (parsed == null) return null;
        return new EnhancedSummaryResult(
                parsed.path("executiveSummary").asText("").trim(),
                readStrings(parsed.path("additionalCorrelations")),
                readStrings(parsed.path("questionsForDoctor")),
                getModelName()
        );
    }

    public EnhancedAnswerResult answerGroundedQuestion(String question, String patientLabel, String groundedEvidenceJson) {
        if (!isConfigured()) {
            return null;
        }
        String prompt = """
                You are a grounded health-record assistant inside FamCura AI.
                Answer the user's question using ONLY the provided Grounded Evidence JSON.

                STRICT RULES:
                - If the requested information is NOT present in the evidence JSON, say so clearly and calmly. Do NOT guess.
                - NEVER diagnose, prescribe, change dosages, or advise stopping medication.
                - Separate documented facts from plain-language explanation.
                - Preserve exact recorded dates, numeric values, and units.

                Patient Scope: %s
                User Question: %s

                Grounded Evidence JSON:
                %s

                Return ONLY valid JSON (no markdown fences):
                {
                  "answer": "Clear grounded answer.",
                  "factSummary": "Exact recorded facts cited.",
                  "interpretationNote": "Plain-language context or limitation.",
                  "uncertainOrMissing": true,
                  "limitations": ["Specific limitation or missing record"],
                  "followUpQuestions": ["Helpful follow-up question"]
                }
                """.formatted(patientLabel, truncate(question, 500), truncate(groundedEvidenceJson, 12000));

        JsonNode parsed = callGeminiJson(prompt);
        if (parsed == null) return null;
        return new EnhancedAnswerResult(
                parsed.path("answer").asText("").trim(),
                parsed.path("factSummary").asText("").trim(),
                parsed.path("interpretationNote").asText("").trim(),
                parsed.path("uncertainOrMissing").asBoolean(false),
                readStrings(parsed.path("limitations")),
                readStrings(parsed.path("followUpQuestions")),
                getModelName()
        );
    }

    private JsonNode callGeminiJson(String prompt) {
        String baseUrl = StringUtils.hasText(appProperties.getGemini().getBaseUrl())
                ? appProperties.getGemini().getBaseUrl().trim().replaceAll("/+$", "")
                : "https://generativelanguage.googleapis.com/v1beta";
        String model = getModelName();
        try {
            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                    "generationConfig", Map.of("temperature", 0.15, "responseMimeType", "application/json")
            );
            String raw = restClient.post()
                    .uri(baseUrl + "/models/" + model + ":generateContent?key=" + appProperties.getGemini().getApiKey().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            JsonNode root = jsonMapper.readTree(raw);
            String text = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
            String cleaned = stripFences(text);
            JsonNode parsed = jsonMapper.readTree(cleaned);
            return parsed.isObject() ? parsed : null;
        } catch (Exception ex) {
            log.warn("Gemini summary call failed: {}", ex.getClass().getSimpleName());
            return null;
        }
    }

    private String stripFences(String text) {
        String t = text == null ? "" : text.trim();
        if (t.startsWith("```")) {
            int nl = t.indexOf('\n');
            if (nl > 0) t = t.substring(nl + 1);
            int end = t.lastIndexOf("```");
            if (end >= 0) t = t.substring(0, end);
        }
        return t.trim();
    }

    private List<String> readStrings(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode n : node) {
                String v = n.asText("").trim();
                if (!v.isEmpty()) out.add(v);
            }
        }
        return out;
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    public record EnhancedSummaryResult(
            String executiveSummary,
            List<String> additionalCorrelations,
            List<String> questionsForDoctor,
            String modelUsed
    ) {}

    public record EnhancedAnswerResult(
            String answer,
            String factSummary,
            String interpretationNote,
            boolean uncertainOrMissing,
            List<String> limitations,
            List<String> followUpQuestions,
            String modelUsed
    ) {}
}
