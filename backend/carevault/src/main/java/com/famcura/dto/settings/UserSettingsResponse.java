package com.famcura.dto.settings;

import com.famcura.dto.auth.UserSummaryDto;
import com.famcura.entity.ThemePreference;
import com.famcura.entity.User;
import com.famcura.entity.UserSettings;

/**
 * Combined settings payload returned by {@code GET /api/v1/settings} and update endpoints.
 */
public record UserSettingsResponse(
        UserSummaryDto profile,
        NotificationPreferences notifications,
        ThemePreference themePreference,
        PrivacyPreferences privacy
) {
    public record NotificationPreferences(
            boolean emailNotificationsEnabled,
            boolean medicationRemindersEnabled,
            boolean appointmentRemindersEnabled
    ) {
    }

    public record PrivacyPreferences(
            boolean requireAiConfirmation,
            boolean shareSummaryWithCaregivers,
            boolean analyticsOptIn
    ) {
    }

    public static UserSettingsResponse from(User user, UserSettings settings) {
        return new UserSettingsResponse(
                UserSummaryDto.from(user),
                new NotificationPreferences(
                        settings.isEmailNotificationsEnabled(),
                        settings.isMedicationRemindersEnabled(),
                        settings.isAppointmentRemindersEnabled()
                ),
                settings.getThemePreference(),
                new PrivacyPreferences(
                        settings.isRequireAiConfirmation(),
                        settings.isShareSummaryWithCaregivers(),
                        settings.isAnalyticsOptIn()
                )
        );
    }
}
