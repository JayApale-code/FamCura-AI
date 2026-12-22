package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalTime;

/**
 * Per-user medication reminder channel, timezone, timing, and sound preferences.
 */
@Entity
@Table(
        name = "medication_reminder_preferences",
        indexes = {
                @Index(name = "idx_med_rem_pref_user", columnList = "user_id", unique = true)
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MedicationReminderPreference extends BaseEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "timezone", nullable = false, length = 64)
    @Builder.Default
    private String timezone = "UTC";

    @Column(name = "in_app_enabled", nullable = false)
    @Builder.Default
    private boolean inAppEnabled = true;

    @Column(name = "browser_enabled", nullable = false)
    @Builder.Default
    private boolean browserEnabled = true;

    @Column(name = "web_push_enabled", nullable = false)
    @Builder.Default
    private boolean webPushEnabled = false;

    @Column(name = "sound_enabled", nullable = false)
    @Builder.Default
    private boolean soundEnabled = true;

    @Column(name = "sound_tone", nullable = false, length = 30)
    @Builder.Default
    private String soundTone = "SOFT_CHIME";

    @Column(name = "upcoming_lead_minutes", nullable = false)
    @Builder.Default
    private int upcomingLeadMinutes = 15;

    @Column(name = "missed_grace_minutes", nullable = false)
    @Builder.Default
    private int missedGraceMinutes = 60;

    @Column(name = "default_snooze_minutes", nullable = false)
    @Builder.Default
    private int defaultSnoozeMinutes = 15;

    @Column(name = "quiet_hours_start")
    private LocalTime quietHoursStart;

    @Column(name = "quiet_hours_end")
    private LocalTime quietHoursEnd;
}
