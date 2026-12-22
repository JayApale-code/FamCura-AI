package com.famcura.dto.medication;

import com.famcura.entity.InventoryUnit;
import com.famcura.entity.MealInstruction;
import com.famcura.entity.MedicationForm;
import com.famcura.entity.MedicationFrequency;
import com.famcura.entity.MedicationStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Full medication response DTO (never exposes JPA entities directly).
 */
public record MedicationResponse(
        Long id,
        Long familyMemberId,
        String familyMemberName,
        String familyMemberRelationship,
        String name,
        String genericName,
        String brandName,
        String category,
        String dosage,
        String strength,
        MedicationForm form,
        String formLabel,
        MedicationStatus status,
        String statusLabel,
        String prescribedBy,
        String facilityName,
        LocalDate prescriptionDate,
        String prescriptionReference,
        Long prescriptionDocumentId,
        String prescriptionDocumentTitle,
        String prescriptionNotes,
        MedicationFrequency frequencyType,
        String frequencyLabel,
        MealInstruction mealInstruction,
        String mealInstructionLabel,
        LocalDate startDate,
        LocalDate endDate,
        boolean ongoing,
        String timezone,
        BigDecimal unitsPerDose,
        String specialInstructions,
        String doctorNotes,
        String patientNotes,
        boolean remindersEnabled,
        boolean soundEnabled,
        int upcomingLeadMinutes,
        int missedGraceMinutes,
        Instant pausedAt,
        Instant completedAt,
        Instant archivedAt,
        Instant createdAt,
        Instant updatedAt,
        List<ScheduleDto> schedules,
        InventoryDto inventory,
        Instant nextScheduledDoseUtc,
        boolean lowStock,
        boolean expiringSoon,
        boolean expired,
        boolean needsReview
) {
    public record ScheduleDto(
            Long id,
            LocalTime timeOfDay,
            String daysOfWeek,
            String label,
            BigDecimal doseAmountOverride,
            boolean enabled
    ) {}

    public record InventoryDto(
            boolean stockTrackingEnabled,
            BigDecimal initialQuantity,
            BigDecimal currentQuantity,
            InventoryUnit unit,
            String unitLabel,
            BigDecimal lowStockThreshold,
            LocalDate purchaseDate,
            LocalDate expiryDate
    ) {}
}
