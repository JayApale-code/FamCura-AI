package com.famcura.dto.medication;

import com.famcura.entity.InventoryUnit;
import com.famcura.entity.MealInstruction;
import com.famcura.entity.MedicationForm;
import com.famcura.entity.MedicationFrequency;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Request payload for creating or updating a medication.
 * Dosages and schedules must always come from explicit user input or prescription.
 */
public record MedicationRequest(
        Long familyMemberId,

        @NotBlank(message = "Medicine name is required")
        @Size(max = 160, message = "Medicine name must be at most 160 characters")
        String name,

        @Size(max = 160)
        String genericName,

        @Size(max = 160)
        String brandName,

        @Size(max = 100)
        String category,

        @Size(max = 100)
        String dosage,

        @Size(max = 80)
        String strength,

        @NotNull(message = "Medicine form is required")
        MedicationForm form,

        // Prescription details
        @Size(max = 150)
        String prescribedBy,

        @Size(max = 180)
        String facilityName,

        LocalDate prescriptionDate,

        @Size(max = 120)
        String prescriptionReference,

        Long prescriptionDocumentId,

        @Size(max = 1500)
        String prescriptionNotes,

        // Schedule
        @NotNull(message = "Frequency is required")
        MedicationFrequency frequencyType,

        @NotNull(message = "Meal instruction is required")
        MealInstruction mealInstruction,

        @NotNull(message = "Start date is required")
        LocalDate startDate,

        LocalDate endDate,

        boolean ongoing,

        @Size(max = 64)
        String timezone,

        @DecimalMin(value = "0.01", message = "Units per dose must be positive when provided")
        BigDecimal unitsPerDose,

        @Size(max = 1000)
        String specialInstructions,

        @Size(max = 1500)
        String doctorNotes,

        @Size(max = 1500)
        String patientNotes,

        // Reminders
        Boolean remindersEnabled,
        Boolean soundEnabled,

        @Min(0) @Max(240)
        Integer upcomingLeadMinutes,

        @Min(5) @Max(720)
        Integer missedGraceMinutes,

        @NotEmpty(message = "At least one scheduled time is required")
        @Valid
        List<ScheduleSlotRequest> schedules,

        @Valid
        InventorySetupRequest inventory
) {
    public record ScheduleSlotRequest(
            @NotNull(message = "Scheduled time is required")
            LocalTime timeOfDay,
            @Size(max = 32)
            String daysOfWeek,
            @Size(max = 60)
            String label,
            @DecimalMin(value = "0.01", message = "Dose override must be positive")
            BigDecimal doseAmountOverride,
            Boolean enabled
    ) {}

    public record InventorySetupRequest(
            Boolean stockTrackingEnabled,
            @DecimalMin(value = "0.00", message = "Initial quantity cannot be negative")
            BigDecimal initialQuantity,
            @DecimalMin(value = "0.00", message = "Current quantity cannot be negative")
            BigDecimal currentQuantity,
            InventoryUnit unit,
            @DecimalMin(value = "0.00", message = "Low stock threshold cannot be negative")
            BigDecimal lowStockThreshold,
            LocalDate purchaseDate,
            LocalDate expiryDate
    ) {}
}
