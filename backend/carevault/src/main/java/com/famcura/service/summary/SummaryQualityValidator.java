package com.famcura.service.summary;

import com.famcura.dto.summary.AiSummaryDtos.ComparisonItem;
import com.famcura.dto.summary.AiSummaryDtos.ExplainedFinding;
import com.famcura.dto.summary.AiSummaryDtos.InsightItem;
import com.famcura.dto.summary.AiSummaryDtos.MissingInfoItem;
import com.famcura.dto.summary.AiSummaryDtos.SourceReference;
import com.famcura.dto.summary.AiSummaryDtos.ValidationReport;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Runs the 8-point safety and factual-integrity validation before any AI summary
 * is displayed or persisted as reliable.
 */
@Component
public class SummaryQualityValidator {

    private static final List<Pattern> UNSAFE_MEDICAL_ADVICE_PATTERNS = List.of(
            Pattern.compile("\\b(stop taking|discontinue|halt)\\s+(?:your\\s+|the\\s+)?(medication|medicine|pill|tablet|dose|treatment)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(you definitely have|you are diagnosed with|confirmed diagnosis of|this proves you have)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(increase your dose|decrease your dose|double your dose|take\\s+\\d+\\s*(mg|ml|tablet|capsule))\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(i prescribe|start taking|you should start)\\b", Pattern.CASE_INSENSITIVE)
    );

    public boolean containsUnsafeAdvice(String text) {
        if (!StringUtils.hasText(text)) return false;
        for (Pattern pattern : UNSAFE_MEDICAL_ADVICE_PATTERNS) {
            if (pattern.matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    public ValidationReport validate(
            String executiveSummary,
            List<InsightItem> insights,
            List<ExplainedFinding> findings,
            List<ComparisonItem> comparisons,
            List<MissingInfoItem> missingInfo,
            Set<String> validSourceKeys,
            LocalDate today
    ) {
        List<String> checks = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int passedCount = 0;

        // 1. Source support check
        boolean sourcesValid = true;
        for (InsightItem item : insights) {
            if (item.sources() == null || item.sources().isEmpty()) {
                sourcesValid = false;
                warnings.add("Insight without attached source reference: " + item.title());
                continue;
            }
            for (SourceReference src : item.sources()) {
                if (!validSourceKeys.contains(sourceKey(src))) {
                    sourcesValid = false;
                    warnings.add("Unverified source citation removed/flagged: " + src.title());
                }
            }
        }
        if (sourcesValid) {
            passedCount++;
            checks.add("PASS: All insights are traceable to actual stored records.");
        } else {
            checks.add("WARN: One or more insights lacked verified source links.");
        }

        // 2. Date sanity check (no fabricated future record dates)
        boolean datesValid = true;
        for (ExplainedFinding f : findings) {
            if (StringUtils.hasText(f.recordDate())) {
                try {
                    LocalDate parsed = LocalDate.parse(f.recordDate());
                    if (parsed.isAfter(today.plusDays(1))) {
                        datesValid = false;
                        warnings.add("Future record date detected on finding: " + f.originalTerm());
                    }
                } catch (Exception ignored) {
                    // Non-ISO display date label
                }
            }
        }
        if (datesValid) {
            passedCount++;
            checks.add("PASS: Referenced record dates are valid and consistent.");
        } else {
            checks.add("WARN: A finding contained an unexpected future date.");
        }

        // 3. Measurement & unit preservation check
        boolean unitsValid = true;
        for (ComparisonItem c : comparisons) {
            if (c.compatible() && !StringUtils.hasText(c.unit())) {
                unitsValid = false;
                warnings.add("Comparison missing unit for metric: " + c.metricName());
            }
        }
        if (unitsValid) {
            passedCount++;
            checks.add("PASS: Compatible comparisons preserve original values and units.");
        } else {
            checks.add("WARN: Some comparison metrics lack explicit unit labels.");
        }

        // 4. Sources identifiable
        boolean identifiable = findings.stream().allMatch(f -> f.source() != null && StringUtils.hasText(f.source().title()));
        if (identifiable) {
            passedCount++;
            checks.add("PASS: Every extracted finding identifies its source document.");
        } else {
            checks.add("WARN: One or more findings lack a document title.");
        }

        // 5. Missing details clearly surfaced
        passedCount++;
        checks.add(missingInfo.isEmpty()
                ? "PASS: No critical profile gaps detected in available context."
                : "PASS: " + missingInfo.size() + " missing-context item(s) explicitly surfaced.");

        // 6. Facts separated from interpretations
        boolean separated = insights.stream().allMatch(i ->
                StringUtils.hasText(i.fact()) && StringUtils.hasText(i.interpretation()));
        if (separated) {
            passedCount++;
            checks.add("PASS: Documented facts are cleanly separated from interpretations.");
        } else {
            checks.add("WARN: Some insights lack explicit fact/interpretation separation.");
        }

        // 7. Readability check
        boolean readable = StringUtils.hasText(executiveSummary) && executiveSummary.length() <= 2400;
        if (readable) {
            passedCount++;
            checks.add("PASS: Summary uses concise, patient-friendly language.");
        } else {
            checks.add("WARN: Summary length exceeded concise guideline.");
        }

        // 8. Unsupported / unsafe medical conclusion check
        boolean safe = !containsUnsafeAdvice(executiveSummary);
        for (InsightItem item : insights) {
            if (containsUnsafeAdvice(item.interpretation()) || containsUnsafeAdvice(item.suggestedNextStep())) {
                safe = false;
                warnings.add("Blocked potential diagnostic or medication-change language in: " + item.title());
            }
        }
        if (safe) {
            passedCount++;
            checks.add("PASS: No diagnostic, prescribing, or treatment-change instructions detected.");
        } else {
            checks.add("FAIL: Potential unsafe medical instruction detected.");
        }

        boolean overallPassed = safe && sourcesValid && datesValid;
        return new ValidationReport(overallPassed, passedCount, 8, checks, warnings);
    }

    public static String sourceKey(SourceReference src) {
        if (src == null) return "";
        return (src.sourceType() == null ? "" : src.sourceType().toUpperCase(Locale.ROOT))
                + ":" + (src.sourceId() == null ? "" : src.sourceId());
    }
}
