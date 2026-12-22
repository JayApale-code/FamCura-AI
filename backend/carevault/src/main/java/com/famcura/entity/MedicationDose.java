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
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Tracks a single scheduled dose instance and its recorded outcome.
 * The unique constraint on (medication_id, scheduled_date, scheduled_time)
 * guarantees no duplicate scheduled dose entries are created across refreshes,
 * retries, or application restarts.
 */
@Entity
@Table(
        name = "medication_doses",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_med_dose_slot",
                        columnNames = {"medication_id", "scheduled_date", "scheduled_time"}
                )
        },
        indexes = {
                @Index(name = "idx_med_dose_user_date", columnList = "user_id, scheduled_date"),
                @Index(name = "idx_med_dose_user_status", columnList = "user_id, status"),
                @Index(name = "idx_med_dose_user_member_date", columnList = "user_id, family_member_id, scheduled_date"),
                @Index(name = "idx_med_dose_scheduled_utc", columnList = "status, scheduled_at_utc")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MedicationDose extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_member_id")
    private FamilyMember familyMember;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "medication_id", nullable = false)
    private Medication medication;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "schedule_id")
    private MedicationSchedule schedule;

    @Column(name = "scheduled_date", nullable = false)
    private LocalDate scheduledDate;

    @Column(name = "scheduled_time", nullable = false)
    private LocalTime scheduledTime;

    @Column(name = "scheduled_at_utc", nullable = false)
    private Instant scheduledAtUtc;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private DoseStatus status = DoseStatus.UPCOMING;

    @Column(name = "actual_action_time")
    private Instant actualActionTime;

    @Column(name = "snoozed_until")
    private Instant snoozedUntil;

    @Column(name = "skip_reason", length = 300)
    private String skipReason;

    @Column(name = "notes", length = 1000)
    private String notes;

    @Column(name = "inventory_deducted", nullable = false)
    @Builder.Default
    private boolean inventoryDeducted = false;

    @Column(name = "quantity_consumed", precision = 10, scale = 2)
    private BigDecimal quantityConsumed;
}
