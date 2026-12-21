package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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

/**
 * Stores notification, theme, and privacy preferences for a single {@link User}.
 *
 * Kept logically separate from both {@code users} (authentication credentials)
 * and {@code family_members} (health profiles) for clean separation of concerns.
 */
@Entity
@Table(
        name = "user_settings",
        indexes = {
                @Index(name = "idx_user_settings_user_id", columnList = "user_id", unique = true)
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserSettings extends BaseEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "email_notifications_enabled", nullable = false)
    @Builder.Default
    private boolean emailNotificationsEnabled = true;

    @Column(name = "medication_reminders_enabled", nullable = false)
    @Builder.Default
    private boolean medicationRemindersEnabled = true;

    @Column(name = "appointment_reminders_enabled", nullable = false)
    @Builder.Default
    private boolean appointmentRemindersEnabled = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "theme_preference", nullable = false, length = 15)
    @Builder.Default
    private ThemePreference themePreference = ThemePreference.SYSTEM;

    @Column(name = "require_ai_confirmation", nullable = false)
    @Builder.Default
    private boolean requireAiConfirmation = true;

    @Column(name = "share_summary_with_caregivers", nullable = false)
    @Builder.Default
    private boolean shareSummaryWithCaregivers = false;

    @Column(name = "analytics_opt_in", nullable = false)
    @Builder.Default
    private boolean analyticsOptIn = false;
}
