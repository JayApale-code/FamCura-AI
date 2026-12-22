package com.famcura.service.summary;

import com.famcura.dto.summary.AiSummaryDtos.InsightItem;
import com.famcura.dto.summary.AiSummaryDtos.SourceReference;
import com.famcura.dto.summary.AiSummaryDtos.ValidationReport;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SummaryQualityValidatorTest {

    private final SummaryQualityValidator validator = new SummaryQualityValidator();

    @Test
    void containsUnsafeAdvice_catchesDiagnosisAndMedicationChanges() {
        assertThat(validator.containsUnsafeAdvice("You should stop taking your medication immediately.")).isTrue();
        assertThat(validator.containsUnsafeAdvice("You are diagnosed with diabetes.")).isTrue();
        assertThat(validator.containsUnsafeAdvice("Increase your dose tomorrow.")).isTrue();
        assertThat(validator.containsUnsafeAdvice("Your recorded value is flagged high by the lab; discuss with your doctor.")).isFalse();
    }

    @Test
    void validate_passesCleanGroundedSummary() {
        SourceReference src = new SourceReference("DOCUMENT", 1L, "Blood Test", "2026-12-01", "HbA1c", "VERIFIED", "vault.html");
        InsightItem insight = new InsightItem("HbA1c", "LAB", "6.2% on 2026-12-01", "Average 3-month glucose marker", "Context", "Discuss with doctor", "HIGH", List.of(src));

        ValidationReport report = validator.validate(
                "Summary of verified lab report.", List.of(insight), List.of(), List.of(), List.of(),
                Set.of("DOCUMENT:1"), LocalDate.of(2026, 12, 22)
        );
        assertThat(report.passed()).isTrue();
        assertThat(report.checksPassed()).isEqualTo(8);
    }

    @Test
    void validate_failsWhenSourceMissingOrUnsafeAdvicePresent() {
        SourceReference bogus = new SourceReference("DOCUMENT", 999L, "Ghost Doc", "2026-12-01", "Lab", "VERIFIED", "vault.html");
        InsightItem insight = new InsightItem("Bad", "LAB", "Fact", "You definitely have hypertension.", "Why", "Stop taking your medication.", "HIGH", List.of(bogus));

        ValidationReport report = validator.validate(
                "Unsafe text", List.of(insight), List.of(), List.of(), List.of(),
                Set.of("DOCUMENT:1"), LocalDate.of(2026, 12, 22)
        );
        assertThat(report.passed()).isFalse();
        assertThat(report.warnings()).isNotEmpty();
    }
}
