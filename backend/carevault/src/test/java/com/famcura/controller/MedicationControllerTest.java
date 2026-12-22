package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.medication.MedicationDoseResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.MedicationStatsResponse;
import com.famcura.dto.medication.MedicationResponse;
import com.famcura.entity.DoseStatus;
import com.famcura.entity.MealInstruction;
import com.famcura.entity.MedicationForm;
import com.famcura.entity.MedicationFrequency;
import com.famcura.entity.MedicationStatus;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.medication.MedicationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MedicationController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class MedicationControllerTest {

    private static final Long AUTH_USER_ID = 11L;
    private static final String AUTH_EMAIL = "jay@example.com";
    private static final String VALID_JWT = "valid.med.jwt";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private MedicationService medicationService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    private void mockAuth() {
        User user = User.builder().fullName("Jay").email(AUTH_EMAIL).passwordHash("h").role(Role.USER).enabled(true).build();
        user.setId(AUTH_USER_ID);
        when(jwtService.extractEmail(VALID_JWT)).thenReturn(AUTH_EMAIL);
        when(customUserDetailsService.loadUserByUsername(AUTH_EMAIL)).thenReturn(new CustomUserDetails(user));
        when(jwtService.isTokenValid(eq(VALID_JWT), any())).thenReturn(true);
    }

    @Test
    void stats_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/medications/stats"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(medicationService);
    }

    @Test
    void create_validMedicationReturns201() throws Exception {
        mockAuth();
        MedicationResponse created = new MedicationResponse(
                1L, null, "Myself", "SELF", "Metformin", "Metformin", null, "Diabetes", "1 tablet", "500 mg",
                MedicationForm.TABLET, "Tablet", MedicationStatus.ACTIVE, "Active",
                "Dr. Rao", null, null, null, null, null, null,
                MedicationFrequency.ONCE_DAILY, "Once Daily", MealInstruction.AFTER_FOOD, "After Food",
                LocalDate.of(2026, 12, 22), null, true, "UTC", null, null, null, null,
                true, true, 15, 60, null, null, null, Instant.now(), Instant.now(),
                List.of(), null, null, false, false, false, false
        );
        when(medicationService.create(eq(AUTH_USER_ID), any())).thenReturn(created);

        String body = """
                {
                  "name": "Metformin",
                  "form": "TABLET",
                  "frequencyType": "ONCE_DAILY",
                  "mealInstruction": "AFTER_FOOD",
                  "startDate": "2026-12-22",
                  "ongoing": true,
                  "schedules": [{ "timeOfDay": "08:00:00", "label": "Morning" }]
                }
                """;

        mockMvc.perform(post("/api/v1/medications")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("Metformin"));
    }

    @Test
    void create_missingSchedulesReturns400() throws Exception {
        mockAuth();
        String body = """
                {
                  "name": "NoScheduleMed",
                  "form": "TABLET",
                  "frequencyType": "ONCE_DAILY",
                  "mealInstruction": "AFTER_FOOD",
                  "startDate": "2026-12-22",
                  "schedules": []
                }
                """;

        mockMvc.perform(post("/api/v1/medications")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void recordDose_returns200() throws Exception {
        mockAuth();
        MedicationDoseResponse resp = new MedicationDoseResponse(
                55L, 1L, "Metformin", null, "1 tablet", "500 mg", MedicationForm.TABLET, "Tablet",
                null, "Myself", "SELF", MealInstruction.AFTER_FOOD, "After Food", null,
                LocalDate.of(2026, 12, 22), LocalTime.of(8, 0), Instant.now(), "UTC", "Morning",
                DoseStatus.TAKEN, Instant.now(), null, null, null, false, null
        );
        when(medicationService.recordDose(eq(AUTH_USER_ID), eq(55L), any())).thenReturn(resp);

        mockMvc.perform(post("/api/v1/medications/doses/55/record")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TAKEN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("TAKEN"));
    }

    @Test
    void stats_authenticatedReturns200() throws Exception {
        mockAuth();
        when(medicationService.getStats(AUTH_USER_ID)).thenReturn(new MedicationStatsResponse(
                2, 1, 1, 0, 0, 0, 1, 0, 0, 0, 0, 0, 100.0, 1, 1, "formula", List.of()
        ));

        mockMvc.perform(get("/api/v1/medications/stats")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalActive").value(2));
    }
}
