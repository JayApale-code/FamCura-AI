package com.famcura.dto.medication;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class MedicationOverviewDtos {
    private MedicationOverviewDtos() {}

    public record MedicationStatsResponse(
            long totalActive,
            long dueToday,
            long takenToday,
            long upcomingToday,
            long missedToday,
            long skippedToday,
            long runningLow,
            long expiringSoon,
            long expired,
            long paused,
            long completed,
            long archived,
            double adherencePercent30d,
            long takenCount30d,
            long recordedOutcomeCount30d,
            String adherenceExplanation,
            List<MemberMedicationSummary> members
    ) {}

    public record MemberMedicationSummary(
            String scope,
            Long familyMemberId,
            String fullName,
            String relationship,
            String profileImageUrl,
            long activeMedications,
            long dueToday,
            long runningLow,
            double adherencePercent30d
    ) {}

    public record MedicationPageResponse<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {}

    public record CalendarDaySummary(
            LocalDate date,
            long totalDoses,
            long taken,
            long upcoming,
            long due,
            long snoozed,
            long skipped,
            long missed,
            List<MedicationDoseResponse> doses
    ) {}

    public record AdherenceReportResponse(
            LocalDate fromDate,
            LocalDate toDate,
            long totalScheduled,
            long taken,
            long skipped,
            long missed,
            long pending,
            double adherencePercent,
            String calculationFormula,
            Map<String, Double> byMemberPercent
    ) {}

    public record SafetyCenterResponse(
            List<SafetyIssue> issues,
            List<ScheduleOverlapGroup> scheduleOverlaps,
            List<MemberAllergyNote> allergyNotes,
            String safetyDisclaimer
    ) {}

    public record SafetyIssue(
            String severity,
            String code,
            Long medicationId,
            String medicationName,
            String patientName,
            String title,
            String description
    ) {}

    public record ScheduleOverlapGroup(
            String timeSlot,
            String patientName,
            List<String> medicationNames,
            String note
    ) {}

    public record MemberAllergyNote(
            String patientName,
            String relationship,
            String noteExcerpt,
            String verificationNotice
    ) {}

    public record MedicationDetailResponse(
            MedicationResponse medication,
            List<MedicationDoseResponse> recentDoses,
            List<InventoryDtos.RefillHistoryResponse> refillHistory,
            double adherencePercent30d,
            long taken30d,
            long missed30d,
            long skipped30d
    ) {}

    public record AiAssistantRequest(
            Long medicationId,
            String question,
            String rawPrescriptionText
    ) {}

    public record AiAssistantResponse(
            boolean available,
            String status,
            String answer,
            List<String> keyTermsExplained,
            List<String> missingOrUnclearInfo,
            List<String> questionsForDoctor,
            String interactionVerificationNotice,
            String modelUsed,
            String disclaimer
    ) {}
}
