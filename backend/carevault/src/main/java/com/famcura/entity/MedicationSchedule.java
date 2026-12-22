package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
import java.time.LocalTime;

/**
 * A recurring scheduled administration time belonging to a {@link Medication}.
 * {@code daysOfWeek} uses comma-separated ISO weekday digits (1=Mon .. 7=Sun);
 * blank or null means every day.
 */
@Entity
@Table(
        name = "medication_schedules",
        indexes = {
                @Index(name = "idx_med_sched_med_enabled", columnList = "medication_id, enabled")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MedicationSchedule extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "medication_id", nullable = false)
    private Medication medication;

    @Column(name = "time_of_day", nullable = false)
    private LocalTime timeOfDay;

    /** Comma-separated ISO day numbers (1=Mon..7=Sun). Null/blank = every day. */
    @Column(name = "days_of_week", length = 32)
    private String daysOfWeek;

    @Column(name = "label", length = 60)
    private String label;

    /** Optional per-slot stock consumption override. */
    @Column(name = "dose_amount_override", precision = 10, scale = 2)
    private BigDecimal doseAmountOverride;

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;
}
