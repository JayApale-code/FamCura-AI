package com.famcura.dto.settings;

import com.famcura.entity.ThemePreference;
import jakarta.validation.constraints.NotNull;

/**
 * Updates notification, appearance theme, and privacy preferences.
 */
public record UpdatePreferencesRequest(
        @NotNull(message = "Email notification preference is required")
        Boolean emailNotificationsEnabled,

        @NotNull(message = "Medication reminder preference is required")
        Boolean medicationRemindersEnabled,

        @NotNull(message = "Appointment reminder preference is required")
        Boolean appointmentRemindersEnabled,

        @NotNull(message = "Theme preference is required")
        ThemePreference themePreference,

        @NotNull(message = "AI confirmation privacy preference is required")
        Boolean requireAiConfirmation,

        @NotNull(message = "Caregiver summary sharing preference is required")
        Boolean shareSummaryWithCaregivers,

        @NotNull(message = "Analytics preference is required")
        Boolean analyticsOptIn
) {
}
