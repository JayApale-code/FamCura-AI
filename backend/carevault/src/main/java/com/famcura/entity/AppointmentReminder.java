package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

import java.time.Instant;

/**
 * Persistent appointment reminder supporting 1 day / 12h / 3h / 1h / 30m / custom
 * lead times with deduplication via unique constraint (appointment_id, minutes_before).
 */
@Entity
@Table(
        name = "appointment_reminders",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_appt_rem_lead",
                        columnNames = {"appointment_id", "minutes_before"}
                )
        },
        indexes = {
                @Index(name = "idx_appt_rem_user_status", columnList = "user_id, status, scheduled_for_utc"),
                @Index(name = "idx_appt_rem_due", columnList = "status, scheduled_for_utc")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppointmentReminder extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_member_id")
    private FamilyMember familyMember;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "appointment_id", nullable = false)
    private Appointment appointment;

    @Column(name = "minutes_before", nullable = false)
    private int minutesBefore;

    @Column(name = "scheduled_for_utc", nullable = false)
    private Instant scheduledForUtc;

    /** PENDING, DELIVERED, SNOOZED, ACKNOWLEDGED, DISMISSED, DISABLED */
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "PENDING";

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @Column(name = "in_app_shown", nullable = false)
    @Builder.Default
    private boolean inAppShown = false;

    @Column(name = "browser_shown", nullable = false)
    @Builder.Default
    private boolean browserShown = false;

    @Column(name = "push_sent", nullable = false)
    @Builder.Default
    private boolean pushSent = false;

    @Column(name = "snoozed_until")
    private Instant snoozedUntil;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "title", nullable = false, length = 180)
    private String title;

    @Column(name = "message", nullable = false, length = 500)
    private String message;
}
