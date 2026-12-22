package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.medication.ReminderDtos.ReminderPreferenceDto;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.medication.MedicationReminderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MedicationReminderController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class MedicationReminderControllerTest {

    private static final Long AUTH_USER_ID = 12L;
    private static final String AUTH_EMAIL = "maya@example.com";
    private static final String VALID_JWT = "valid.rem.jwt";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private MedicationReminderService reminderService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    private void mockAuth() {
        User user = User.builder().fullName("Maya").email(AUTH_EMAIL).passwordHash("h").role(Role.USER).enabled(true).build();
        user.setId(AUTH_USER_ID);
        when(jwtService.extractEmail(VALID_JWT)).thenReturn(AUTH_EMAIL);
        when(customUserDetailsService.loadUserByUsername(AUTH_EMAIL)).thenReturn(new CustomUserDetails(user));
        when(jwtService.isTokenValid(eq(VALID_JWT), any())).thenReturn(true);
    }

    @Test
    void active_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/medication-reminders/active"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(reminderService);
    }

    @Test
    void preferences_authenticatedReturns200() throws Exception {
        mockAuth();
        when(reminderService.getPreferences(AUTH_USER_ID)).thenReturn(new ReminderPreferenceDto(
                "Asia/Kolkata", true, true, false, true, "SOFT_CHIME", 15, 60, 15, null, null,
                false, "", 0, "Notice"
        ));

        mockMvc.perform(get("/api/v1/medication-reminders/preferences")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.timezone").value("Asia/Kolkata"))
                .andExpect(jsonPath("$.data.webPushConfigured").value(false));
    }

    @Test
    void active_authenticatedReturnsList() throws Exception {
        mockAuth();
        when(reminderService.getActiveDueReminders(AUTH_USER_ID)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/medication-reminders/active")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    void upcoming_authenticatedReturnsList() throws Exception {
        mockAuth();
        when(reminderService.getUpcomingReminders(AUTH_USER_ID)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/medication-reminders/upcoming")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    void toggleScheduleSlot_returnsUpdatedFlag() throws Exception {
        mockAuth();
        when(reminderService.toggleScheduleSlot(AUTH_USER_ID, 25L, false)).thenReturn(false);

        mockMvc.perform(patch("/api/v1/medication-reminders/schedules/25/toggle?enabled=false")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false));
    }

    @Test
    void toggleMedicationReminders_returnsUpdatedFlag() throws Exception {
        mockAuth();
        when(reminderService.toggleMedicationReminders(AUTH_USER_ID, 9L, true)).thenReturn(true);

        mockMvc.perform(patch("/api/v1/medication-reminders/medications/9/toggle?enabled=true")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true));
    }
}
