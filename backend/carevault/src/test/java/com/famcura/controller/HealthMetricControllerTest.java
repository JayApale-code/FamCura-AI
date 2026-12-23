package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.metrics.HealthMetricDtos.BmiSummary;
import com.famcura.dto.metrics.HealthMetricDtos.MetricDashboardResponse;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.metrics.HealthMetricService;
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

@WebMvcTest(HealthMetricController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class HealthMetricControllerTest {

    private static final Long UID = 21L;
    private static final String EMAIL = "metrics@example.com";
    private static final String JWT = "valid.metrics.jwt";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private HealthMetricService metricService;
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
    void dashboard_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/health-metrics/dashboard"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(metricService);
    }

    @Test
    void dashboard_authenticatedReturns200() throws Exception {
        mockAuth();
        when(metricService.getDashboard(UID, "ALL")).thenReturn(new MetricDashboardResponse(
                "ALL", "Family Health Overview", 5, 2, null,
                new BmiSummary(false, null, null, null, null, "Notice"),
                List.of(), List.of(), List.of(), List.of(), "Disclaimer"
        ));
        mockMvc.perform(get("/api/v1/health-metrics/dashboard").header("Authorization", "Bearer " + JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalReadings").value(5));
    }
}
