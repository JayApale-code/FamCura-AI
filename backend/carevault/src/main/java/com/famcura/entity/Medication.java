package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Core medication record belonging to an authenticated {@link User} and optionally
 * associated with a {@link FamilyMember} (null = account holder "Myself").
 *
 * Pausing, completing, or archiving a medication NEVER deletes historical dose records.
 */
@Entity
@Table(
        name = "medications",
        indexes = {
                @Index(name = "idx_meds_user_status", columnList = "user_id, status"),
                @Index(name = "idx_meds_user_member", columnList = "user_id, family_member_id"),
                @Index(name = "idx_meds_user_name", columnList = "user_id, name"),
                @Index(name = "idx_meds_user_dates", columnList = "user_id, start_date, end_date")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Medication extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /**
     * Null means the medication belongs to the account holder ("Myself").
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_member_id")
    private FamilyMember familyMember;

    @Column(name = "name", nullable = false, length = 160)
    private String name;

    @Column(name = "generic_name", length = 160)
    private String genericName;

    @Column(name = "brand_name", length = 160)
    private String brandName;

    @Column(name = "category", length = 100)
    private String category;

    @Column(name = "dosage", length = 100)
    private String dosage;

    @Column(name = "strength", length = 80)
    private String strength;

    @Enumerated(EnumType.STRING)
    @Column(name = "form", nullable = false, length = 24)
    @Builder.Default
    private MedicationForm form = MedicationForm.TABLET;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private MedicationStatus status = MedicationStatus.ACTIVE;

    // Prescription information
    @Column(name = "prescribed_by", length = 150)
    private String prescribedBy;

    @Column(name = "facility_name", length = 180)
    private String facilityName;

    @Column(name = "prescription_date")
    private LocalDate prescriptionDate;

    @Column(name = "prescription_reference", length = 120)
    private String prescriptionReference;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "prescription_document_id")
    private MedicalDocument prescriptionDocument;

    @Column(name = "prescription_notes", length = 1500)
    private String prescriptionNotes;

    // Schedule configuration (explicit user input only)
    @Enumerated(EnumType.STRING)
    @Column(name = "frequency_type", nullable = false, length = 30)
    @Builder.Default
    private MedicationFrequency frequencyType = MedicationFrequency.ONCE_DAILY;

    @Enumerated(EnumType.STRING)
    @Column(name = "meal_instruction", nullable = false, length = 24)
    @Builder.Default
    private MealInstruction mealInstruction = MealInstruction.NO_SPECIFIC;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "ongoing", nullable = false)
    @Builder.Default
    private boolean ongoing = false;

    @Column(name = "timezone", nullable = false, length = 64)
    @Builder.Default
    private String timezone = "UTC";

    // Explicit stock quantity consumed per confirmed TAKEN dose (nullable = do not auto-deduct)
    @Column(name = "units_per_dose", precision = 10, scale = 2)
    private BigDecimal unitsPerDose;

    // Instructions
    @Column(name = "special_instructions", length = 1000)
    private String specialInstructions;

    @Column(name = "doctor_notes", length = 1500)
    private String doctorNotes;

    @Column(name = "patient_notes", length = 1500)
    private String patientNotes;

    // Per-medication reminder configuration
    @Column(name = "reminders_enabled", nullable = false)
    @Builder.Default
    private boolean remindersEnabled = true;

    @Column(name = "sound_enabled", nullable = false)
    @Builder.Default
    private boolean soundEnabled = true;

    @Column(name = "upcoming_lead_minutes", nullable = false)
    @Builder.Default
    private int upcomingLeadMinutes = 15;

    @Column(name = "missed_grace_minutes", nullable = false)
    @Builder.Default
    private int missedGraceMinutes = 60;

    @Column(name = "paused_at")
    private Instant pausedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "archived_at")
    private Instant archivedAt;
}
