package com.famcura.dto.medication;

import com.famcura.entity.DoseStatus;
import com.famcura.entity.MealInstruction;
import com.famcura.entity.MedicationForm;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

public record MedicationDoseResponse(
        Long id,
        Long medicationId,
        String medicationName,
        String genericName,
        String dosage,
        String strength,
        MedicationForm form,
        String formLabel,
        Long familyMemberId,
        String familyMemberName,
        String familyMemberRelationship,
        MealInstruction mealInstruction,
        String mealInstructionLabel,
        String specialInstructions,
        LocalDate scheduledDate,
        LocalTime scheduledTime,
        Instant scheduledAtUtc,
        String timezone,
        String timeBucket,
        DoseStatus status,
        Instant actualActionTime,
        Instant snoozedUntil,
        String skipReason,
        String notes,
        boolean inventoryDeducted,
        BigDecimal quantityConsumed
) {
    public record RecordDoseRequest(
            @NotNull(message = "Dose status is required")
            DoseStatus status,
            @Size(max = 300)
            String skipReason,
            @Size(max = 1000)
            String notes,
            Instant actionTime,
            @Min(5) @Max(240)
            Integer snoozeMinutes
    ) {}
}
