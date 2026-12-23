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

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Recurring reminder to record a health measurement (kept strictly separate
 * from medication reminders).
 */
@Entity
@Table(
        name = "health_metric_reminders",
        indexes = {
                @Index(name = "idx_metric_rem_user_enabled", columnList = "user_id, enabled"),
                @Index(name = "idx_metric_rem_next", columnList = "enabled, next_due_at_utc")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthMetricReminder extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_member_id")
    private FamilyMember familyMember;

    @Enumerated(EnumType.STRING)
    @Column(name = "metric_type", nullable = false, length = 32)
    private HealthMetricType metricType;

    @Column(name = "title", nullable = false, length = 140)
    private String title;

    /** DAILY, WEEKLY, SELECTED_DAYS, ONCE */
    @Column(name = "recurrence", nullable = false, length = 20)
    @Builder.Default
    private String recurrence = "DAILY";

    /** Comma-separated ISO weekdays (1=Mon..7=Sun) for WEEKLY / SELECTED_DAYS. */
    @Column(name = "days_of_week", length = 32)
    private String daysOfWeek;

    @Column(name = "reminder_date")
    private LocalDate reminderDate;

    @Column(name = "reminder_time", nullable = false)
    private LocalTime reminderTime;

    @Column(name = "timezone", nullable = false, length = 64)
    @Builder.Default
    private String timezone = "UTC";

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @Column(name = "snoozed_until")
    private Instant snoozedUntil;

    @Column(name = "next_due_at_utc")
    private Instant nextDueAtUtc;

    @Column(name = "last_completed_at")
    private Instant lastCompletedAt;

    @Column(name = "last_shown_at")
    private Instant lastShownAt;

    @Column(name = "notes", length = 400)
    private String notes;
}
