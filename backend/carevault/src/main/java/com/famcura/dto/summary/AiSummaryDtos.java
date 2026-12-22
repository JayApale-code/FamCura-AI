package com.famcura.dto.summary;

import com.famcura.entity.SummaryType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class AiSummaryDtos {
    private AiSummaryDtos() {}

    public record GenerateSummaryRequest(
            String familyMemberScope,
            @NotNull(message = "Summary type is required")
            SummaryType summaryType
    ) {}

    public record AskRecordsRequest(
            String familyMemberScope,
            @NotBlank(message = "Please enter a question")
            @Size(max = 500, message = "Question must be at most 500 characters")
            String question
    ) {}

    public record SourceReference(
            String sourceType, // DOCUMENT, MEDICATION, FAMILY_PROFILE, DOSE_HISTORY
            Long sourceId,
            String title,
            String recordDate,
            String section,
            String verificationStatus, // VERIFIED, AI_DRAFT, USER_RECORDED
            String linkUrl
    ) {}

    public record InsightItem(
            String title,
            String category, // CORRELATION, CHANGE, MEDICATION, LAB, SAFETY, FOLLOW_UP
            String fact,
            String interpretation,
            String whyItMatters,
            String suggestedNextStep,
            String confidence, // HIGH, MEDIUM, LOW
            List<SourceReference> sources
    ) {}

    public record ExplainedFinding(
            String originalTerm,
            String simpleExplanation,
            String recordedValue,
            String unit,
            String referenceRange,
            String flag,
            String recordDate,
            String context,
            String limitation,
            SourceReference source
    ) {}

    public record ComparisonItem(
            String metricName,
            String unit,
            String earlierDate,
            String earlierValue,
            String latestDate,
            String latestValue,
            String direction, // INCREASED, DECREASED, UNCHANGED, INCOMPATIBLE
            String explanation,
            boolean compatible,
            List<SourceReference> sources
    ) {}

    public record MissingInfoItem(
            String area,
            String message,
            String impact,
            String actionLink
    ) {}

    public record ValidationReport(
            boolean passed,
            int checksPassed,
            int totalChecks,
            List<String> checks,
            List<String> warnings
    ) {}

    public record FreshnessStatus(
            boolean hasPreviousSummary,
            boolean upToDate,
            Instant lastGeneratedAt,
            int newDocumentsCount,
            int newMedicationsCount,
            int newDoseOutcomesCount,
            List<String> newRecordTitles,
            String message
    ) {}

    public record SummaryContextResponse(
            String familyMemberScope,
            String patientLabel,
            int totalDocuments,
            int verifiedDocuments,
            int aiDraftDocuments,
            int activeMedications,
            int historicalMedications,
            int doseOutcomes30d,
            double adherencePercent30d,
            boolean hasAllergyInfo,
            boolean geminiConfigured,
            FreshnessStatus freshness,
            List<MemberOption> members
    ) {}

    public record MemberOption(
            String scope,
            String label,
            String relationship,
            int documentCount,
            int activeMedicationCount
    ) {}

    public record HealthSummaryResponse(
            Long id,
            String familyMemberScope,
            String patientLabel,
            SummaryType summaryType,
            String summaryTypeLabel,
            String title,
            String executiveSummary,
            String generationMode,
            String modelUsed,
            Instant generatedAt,
            int documentCount,
            int medicationCount,
            int doseOutcomeCount,
            FreshnessStatus freshness,
            ValidationReport validation,
            List<InsightItem> insights,
            List<String> correlations,
            List<ExplainedFinding> explainedFindings,
            List<ComparisonItem> comparisons,
            List<MissingInfoItem> missingInformation,
            List<String> questionsForDoctor,
            List<SourceReference> allSources,
            String disclaimer
    ) {}

    public record HealthSummaryListItem(
            Long id,
            String familyMemberScope,
            String patientLabel,
            SummaryType summaryType,
            String summaryTypeLabel,
            String title,
            String generationMode,
            Instant generatedAt,
            int documentCount,
            int medicationCount,
            boolean validationPassed,
            boolean outdated
    ) {}

    public record AskRecordsResponse(
            String question,
            String intent,
            String answer,
            String factSummary,
            String interpretationNote,
            boolean uncertainOrMissing,
            boolean refusedUnsafeMedicalAdvice,
            String generationMode,
            String modelUsed,
            List<SourceReference> sources,
            List<String> limitations,
            List<String> followUpQuestions,
            String disclaimer,
            LocalDate answeredOn
    ) {}
}
