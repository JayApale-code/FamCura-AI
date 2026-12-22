package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.auth.UserSummaryDto;
import com.famcura.dto.settings.ChangePasswordRequest;
import com.famcura.dto.settings.UpdatePreferencesRequest;
import com.famcura.dto.settings.UpdateProfileRequest;
import com.famcura.dto.settings.UserSettingsResponse;
import com.famcura.entity.Role;
import com.famcura.entity.ThemePreference;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.settings.UserSettingsService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UserSettingsController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class UserSettingsControllerTest {

    private static final Long AUTH_USER_ID = 12L;
    private static final String AUTH_EMAIL = "vikram@example.com";
    private static final String VALID_JWT = "valid.settings.jwt";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserSettingsService userSettingsService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    private void mockAuthenticatedUser() {
        User user = User.builder()
                .fullName("Vikram Singh")
                .email(AUTH_EMAIL)
                .passwordHash("hashed")
                .role(Role.USER)
                .enabled(true)
                .build();
        user.setId(AUTH_USER_ID);
        CustomUserDetails principal = new CustomUserDetails(user);

        when(jwtService.extractEmail(VALID_JWT)).thenReturn(AUTH_EMAIL);
        when(customUserDetailsService.loadUserByUsername(AUTH_EMAIL)).thenReturn(principal);
        when(jwtService.isTokenValid(VALID_JWT, AUTH_EMAIL)).thenReturn(true);
    }

    private UserSettingsResponse sampleSettings(
            String fullName,
            String phoneNumber,
            boolean emailNotifications,
            boolean medicationReminders,
            boolean appointmentReminders,
            ThemePreference themePreference,
            boolean requireAiConfirmation,
            boolean shareSummaryWithCaregivers,
            boolean analyticsOptIn
    ) {
        return new UserSettingsResponse(
                new UserSummaryDto(AUTH_USER_ID, fullName, AUTH_EMAIL, phoneNumber, null, "USER", false, Instant.now()),
                new UserSettingsResponse.NotificationPreferences(
                        emailNotifications,
                        medicationReminders,
                        appointmentReminders
                ),
                themePreference,
                new UserSettingsResponse.PrivacyPreferences(
                        requireAiConfirmation,
                        shareSummaryWithCaregivers,
                        analyticsOptIn
                )
        );
    }

    @Test
    void getSettingsReturnsAuthenticatedUsersSettings() throws Exception {
        mockAuthenticatedUser();
        UserSettingsResponse response = sampleSettings(
                "Vikram Singh", "9876543210",
                true, true, true,
                ThemePreference.SYSTEM,
                true, false, false
        );
        when(userSettingsService.getSettings(AUTH_USER_ID)).thenReturn(response);

        mockMvc.perform(get("/api/v1/settings")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.profile.id").value(AUTH_USER_ID))
                .andExpect(jsonPath("$.data.profile.email").value(AUTH_EMAIL))
                .andExpect(jsonPath("$.data.notifications.emailNotificationsEnabled").value(true))
                .andExpect(jsonPath("$.data.notifications.medicationRemindersEnabled").value(true))
                .andExpect(jsonPath("$.data.notifications.appointmentRemindersEnabled").value(true))
                .andExpect(jsonPath("$.data.themePreference").value("SYSTEM"))
                .andExpect(jsonPath("$.data.privacy.requireAiConfirmation").value(true))
                .andExpect(jsonPath("$.data.privacy.shareSummaryWithCaregivers").value(false))
                .andExpect(jsonPath("$.data.privacy.analyticsOptIn").value(false));

        verify(userSettingsService).getSettings(AUTH_USER_ID);
    }

    @Test
    void updateProfileUpdatesAuthenticatedUsersProfile() throws Exception {
        mockAuthenticatedUser();
        UserSettingsResponse updated = sampleSettings(
                "Vikram R. Singh", "9123456780",
                true, true, true,
                ThemePreference.SYSTEM,
                true, false, false
        );
        when(userSettingsService.updateProfile(eq(AUTH_USER_ID), any(UpdateProfileRequest.class)))
                .thenReturn(updated);

        String payload = """
                {
                  "fullName": "Vikram R. Singh",
                  "phoneNumber": "9123456780"
                }
                """;

        mockMvc.perform(put("/api/v1/settings/profile")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.profile.fullName").value("Vikram R. Singh"))
                .andExpect(jsonPath("$.data.profile.phoneNumber").value("9123456780"));

        ArgumentCaptor<UpdateProfileRequest> captor = ArgumentCaptor.forClass(UpdateProfileRequest.class);
        verify(userSettingsService).updateProfile(eq(AUTH_USER_ID), captor.capture());
        assertThat(captor.getValue().fullName()).isEqualTo("Vikram R. Singh");
        assertThat(captor.getValue().phoneNumber()).isEqualTo("9123456780");
    }

    @Test
    void updateNotificationPreferencesUpdatesSettings() throws Exception {
        mockAuthenticatedUser();
        UserSettingsResponse updated = sampleSettings(
                "Vikram Singh", "9876543210",
                false, true, false,
                ThemePreference.SYSTEM,
                true, false, false
        );
        when(userSettingsService.updatePreferences(eq(AUTH_USER_ID), any(UpdatePreferencesRequest.class)))
                .thenReturn(updated);

        String payload = """
                {
                  "emailNotificationsEnabled": false,
                  "medicationRemindersEnabled": true,
                  "appointmentRemindersEnabled": false,
                  "themePreference": "SYSTEM",
                  "requireAiConfirmation": true,
                  "shareSummaryWithCaregivers": false,
                  "analyticsOptIn": false
                }
                """;

        mockMvc.perform(put("/api/v1/settings/preferences")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.notifications.emailNotificationsEnabled").value(false))
                .andExpect(jsonPath("$.data.notifications.medicationRemindersEnabled").value(true))
                .andExpect(jsonPath("$.data.notifications.appointmentRemindersEnabled").value(false));

        ArgumentCaptor<UpdatePreferencesRequest> captor = ArgumentCaptor.forClass(UpdatePreferencesRequest.class);
        verify(userSettingsService).updatePreferences(eq(AUTH_USER_ID), captor.capture());
        assertThat(captor.getValue().emailNotificationsEnabled()).isFalse();
        assertThat(captor.getValue().medicationRemindersEnabled()).isTrue();
        assertThat(captor.getValue().appointmentRemindersEnabled()).isFalse();
    }

    @Test
    void updateThemePreferenceUpdatesSettings() throws Exception {
        mockAuthenticatedUser();
        UserSettingsResponse updated = sampleSettings(
                "Vikram Singh", "9876543210",
                true, true, true,
                ThemePreference.DARK,
                true, false, false
        );
        when(userSettingsService.updatePreferences(eq(AUTH_USER_ID), any(UpdatePreferencesRequest.class)))
                .thenReturn(updated);

        String payload = """
                {
                  "emailNotificationsEnabled": true,
                  "medicationRemindersEnabled": true,
                  "appointmentRemindersEnabled": true,
                  "themePreference": "DARK",
                  "requireAiConfirmation": true,
                  "shareSummaryWithCaregivers": false,
                  "analyticsOptIn": false
                }
                """;

        mockMvc.perform(put("/api/v1/settings/preferences")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.themePreference").value("DARK"));

        ArgumentCaptor<UpdatePreferencesRequest> captor = ArgumentCaptor.forClass(UpdatePreferencesRequest.class);
        verify(userSettingsService).updatePreferences(eq(AUTH_USER_ID), captor.capture());
        assertThat(captor.getValue().themePreference()).isEqualTo(ThemePreference.DARK);
    }

    @Test
    void updatePrivacyPreferencesUpdatesSettings() throws Exception {
        mockAuthenticatedUser();
        UserSettingsResponse updated = sampleSettings(
                "Vikram Singh", "9876543210",
                true, true, true,
                ThemePreference.LIGHT,
                false, true, true
        );
        when(userSettingsService.updatePreferences(eq(AUTH_USER_ID), any(UpdatePreferencesRequest.class)))
                .thenReturn(updated);

        String payload = """
                {
                  "emailNotificationsEnabled": true,
                  "medicationRemindersEnabled": true,
                  "appointmentRemindersEnabled": true,
                  "themePreference": "LIGHT",
                  "requireAiConfirmation": false,
                  "shareSummaryWithCaregivers": true,
                  "analyticsOptIn": true
                }
                """;

        mockMvc.perform(put("/api/v1/settings/preferences")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.privacy.requireAiConfirmation").value(false))
                .andExpect(jsonPath("$.data.privacy.shareSummaryWithCaregivers").value(true))
                .andExpect(jsonPath("$.data.privacy.analyticsOptIn").value(true));

        ArgumentCaptor<UpdatePreferencesRequest> captor = ArgumentCaptor.forClass(UpdatePreferencesRequest.class);
        verify(userSettingsService).updatePreferences(eq(AUTH_USER_ID), captor.capture());
        assertThat(captor.getValue().requireAiConfirmation()).isFalse();
        assertThat(captor.getValue().shareSummaryWithCaregivers()).isTrue();
        assertThat(captor.getValue().analyticsOptIn()).isTrue();
    }

    @Test
    void updateProfileReturnsValidationErrorsForInvalidPayload() throws Exception {
        mockAuthenticatedUser();

        String invalidPayload = """
                {
                  "fullName": "V",
                  "phoneNumber": "1234567890123456789012345678901"
                }
                """;

        mockMvc.perform(put("/api/v1/settings/profile")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.fullName").exists())
                .andExpect(jsonPath("$.errors.phoneNumber").exists());

        verifyNoInteractions(userSettingsService);
    }

    @Test
    void updatePreferencesReturnsValidationErrorsForMissingFields() throws Exception {
        mockAuthenticatedUser();

        String partialPayload = """
                {
                  "themePreference": "DARK"
                }
                """;

        mockMvc.perform(put("/api/v1/settings/preferences")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(partialPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.emailNotificationsEnabled").exists())
                .andExpect(jsonPath("$.errors.medicationRemindersEnabled").exists())
                .andExpect(jsonPath("$.errors.appointmentRemindersEnabled").exists())
                .andExpect(jsonPath("$.errors.requireAiConfirmation").exists())
                .andExpect(jsonPath("$.errors.shareSummaryWithCaregivers").exists())
                .andExpect(jsonPath("$.errors.analyticsOptIn").exists());

        verifyNoInteractions(userSettingsService);
    }

    @Test
    void allSettingsEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/settings"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(put("/api/v1/settings/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "fullName": "Vikram Singh" }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(put("/api/v1/settings/preferences")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "emailNotificationsEnabled": true,
                                  "medicationRemindersEnabled": true,
                                  "appointmentRemindersEnabled": true,
                                  "themePreference": "DARK",
                                  "requireAiConfirmation": true,
                                  "shareSummaryWithCaregivers": false,
                                  "analyticsOptIn": false
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        verifyNoInteractions(userSettingsService);
    }

    @Test
    void updatesUseAuthenticatedPrincipalAndIgnoreClientSuppliedUserId() throws Exception {
        mockAuthenticatedUser();
        UserSettingsResponse response = sampleSettings(
                "Vikram Singh", "9876543210",
                true, true, true,
                ThemePreference.DARK,
                true, false, false
        );
        when(userSettingsService.updateProfile(eq(AUTH_USER_ID), any(UpdateProfileRequest.class)))
                .thenReturn(response);
        when(userSettingsService.updatePreferences(eq(AUTH_USER_ID), any(UpdatePreferencesRequest.class)))
                .thenReturn(response);

        mockMvc.perform(put("/api/v1/settings/profile")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "userId": 9999,
                                  "fullName": "Vikram Singh",
                                  "phoneNumber": "9876543210"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(put("/api/v1/settings/preferences")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "userId": 9999,
                                  "emailNotificationsEnabled": true,
                                  "medicationRemindersEnabled": true,
                                  "appointmentRemindersEnabled": true,
                                  "themePreference": "DARK",
                                  "requireAiConfirmation": true,
                                  "shareSummaryWithCaregivers": false,
                                  "analyticsOptIn": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(userSettingsService).updateProfile(eq(AUTH_USER_ID), any(UpdateProfileRequest.class));
        verify(userSettingsService).updatePreferences(eq(AUTH_USER_ID), any(UpdatePreferencesRequest.class));
    }

    @Test
    void updateProfileAcceptsValidRasterDataUrlAndRejectsSvg() throws Exception {
        mockAuthenticatedUser();
        String validDataUrl = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/";
        UserSettingsResponse updated = new UserSettingsResponse(
                new UserSummaryDto(AUTH_USER_ID, "Vikram Singh", AUTH_EMAIL, "9876543210", validDataUrl, "USER", false, Instant.now()),
                new UserSettingsResponse.NotificationPreferences(true, true, true),
                ThemePreference.SYSTEM,
                new UserSettingsResponse.PrivacyPreferences(true, false, false)
        );
        when(userSettingsService.updateProfile(eq(AUTH_USER_ID), any(UpdateProfileRequest.class)))
                .thenReturn(updated);

        mockMvc.perform(put("/api/v1/settings/profile")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Vikram Singh",
                                  "phoneNumber": "9876543210",
                                  "profileImageUrl": "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profile.profileImageUrl").value(validDataUrl));

        mockMvc.perform(put("/api/v1/settings/profile")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Vikram Singh",
                                  "profileImageUrl": "data:image/svg+xml;base64,PHN2Zz48L3N2Zz4="
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.profileImageUrl").exists());
    }

    @Test
    void changePasswordUpdatesPasswordForAuthenticatedUser() throws Exception {
        mockAuthenticatedUser();

        mockMvc.perform(put("/api/v1/settings/password")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currentPassword": "OldPassword1",
                                  "newPassword": "NewStrongPassword2"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        ArgumentCaptor<ChangePasswordRequest> captor = ArgumentCaptor.forClass(ChangePasswordRequest.class);
        verify(userSettingsService).changePassword(eq(AUTH_USER_ID), captor.capture());
        assertThat(captor.getValue().currentPassword()).isEqualTo("OldPassword1");
        assertThat(captor.getValue().newPassword()).isEqualTo("NewStrongPassword2");
    }

    @Test
    void changePasswordRejectsWeakPasswordAndUnauthenticatedAccess() throws Exception {
        mockMvc.perform(put("/api/v1/settings/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currentPassword": "OldPassword1",
                                  "newPassword": "NewStrongPassword2"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockAuthenticatedUser();
        mockMvc.perform(put("/api/v1/settings/password")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currentPassword": "",
                                  "newPassword": "weak"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.currentPassword").exists())
                .andExpect(jsonPath("$.errors.newPassword").exists());

        verifyNoInteractions(userSettingsService);
    }

    @Test
    void changePasswordReturnsBadRequestWhenCurrentPasswordIsIncorrect() throws Exception {
        mockAuthenticatedUser();
        doThrow(new BadRequestException("Current password is incorrect"))
                .when(userSettingsService).changePassword(eq(AUTH_USER_ID), any(ChangePasswordRequest.class));

        mockMvc.perform(put("/api/v1/settings/password")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currentPassword": "WrongPassword1",
                                  "newPassword": "NewStrongPassword2"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Current password is incorrect"));
    }
}
