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

import java.time.Instant;

/**
 * Persistent reminder event linked to a single {@link MedicationDose}.
 * The unique constraint on (dose_id, reminder_type) prevents duplicate
 * notifications across restarts, multiple tabs, or scheduler ticks.
 */
@Entity
@Table(
        name = "medication_reminders",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_med_reminder_dose_type",
                        columnNames = {"dose_id", "reminder_type"}
                )
        },
        indexes = {
                @Index(name = "idx_med_rem_user_status", columnList = "user_id, status, scheduled_for_utc"),
                @Index(name = "idx_med_rem_pending", columnList = "status, scheduled_for_utc")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MedicationReminder extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_member_id")
    private FamilyMember familyMember;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "medication_id", nullable = false)
    private Medication medication;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "dose_id", nullable = false)
    private MedicationDose dose;

    @Enumerated(EnumType.STRING)
    @Column(name = "reminder_type", nullable = false, length = 20)
    private ReminderType reminderType;

    @Column(name = "scheduled_for_utc", nullable = false)
    private Instant scheduledForUtc;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private ReminderStatus status = ReminderStatus.PENDING;

    @Column(name = "channel_in_app", nullable = false)
    @Builder.Default
    private boolean channelInApp = true;

    @Column(name = "channel_browser", nullable = false)
    @Builder.Default
    private boolean channelBrowser = true;

    @Column(name = "channel_push", nullable = false)
    @Builder.Default
    private boolean channelPush = true;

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
