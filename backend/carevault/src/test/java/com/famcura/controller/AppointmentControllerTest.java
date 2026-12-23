package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentStatsResponse;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.appointments.AppointmentService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AppointmentController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class AppointmentControllerTest {

    private static final Long UID = 22L;
    private static final String EMAIL = "appt@example.com";
    private static final String JWT = "valid.appt.jwt";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AppointmentService appointmentService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    private void mockAuth() {
        User u = User.builder().fullName("Asha").email(EMAIL).passwordHash("h").role(Role.USER).enabled(true).build();
        u.setId(UID);
        when(jwtService.extractEmail(JWT)).thenReturn(EMAIL);
        when(customUserDetailsService.loadUserByUsername(EMAIL)).thenReturn(new CustomUserDetails(u));
        when(jwtService.isTokenValid(eq(JWT), any())).thenReturn(true);
    }

    @Test
    void stats_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/appointments/stats"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(appointmentService);
    }

    @Test
    void stats_authenticatedReturns200() throws Exception {
        mockAuth();
        when(appointmentService.getStats(UID)).thenReturn(new AppointmentStatsResponse(
                4, 2, 1, 1, 1, 0, null, List.of()
        ));
        mockMvc.perform(get("/api/v1/appointments/stats").header("Authorization", "Bearer " + JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.upcoming").value(2));
    }
}
