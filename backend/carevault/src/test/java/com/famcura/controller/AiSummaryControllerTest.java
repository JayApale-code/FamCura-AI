package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.summary.AiSummaryDtos.AskRecordsResponse;
import com.famcura.dto.summary.AiSummaryDtos.FreshnessStatus;
import com.famcura.dto.summary.AiSummaryDtos.SummaryContextResponse;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.summary.AiSummaryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AiSummaryController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class AiSummaryControllerTest {

    private static final Long AUTH_USER_ID = 15L;
    private static final String AUTH_EMAIL = "sum@example.com";
    private static final String VALID_JWT = "valid.sum.jwt";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AiSummaryService aiSummaryService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    private void mockAuth() {
        User u = User.builder().fullName("Asha").email(AUTH_EMAIL).passwordHash("h").role(Role.USER).enabled(true).build();
        u.setId(AUTH_USER_ID);
        when(jwtService.extractEmail(VALID_JWT)).thenReturn(AUTH_EMAIL);
        when(customUserDetailsService.loadUserByUsername(AUTH_EMAIL)).thenReturn(new CustomUserDetails(u));
        when(jwtService.isTokenValid(eq(VALID_JWT), any())).thenReturn(true);
    }

    @Test
    void context_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/ai-summary/context"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(aiSummaryService);
    }

    @Test
    void context_authenticatedReturns200() throws Exception {
        mockAuth();
        when(aiSummaryService.getContext(AUTH_USER_ID, "ALL")).thenReturn(new SummaryContextResponse(
                "ALL", "All Family Records", 3, 2, 1, 2, 1, 10, 90.0, false, false,
                new FreshnessStatus(false, false, null, 3, 3, 10, List.of(), "No summary yet"),
                List.of()
        ));
        mockMvc.perform(get("/api/v1/ai-summary/context")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalDocuments").value(3));
    }

    @Test
    void ask_authenticatedReturnsGroundedResponse() throws Exception {
        mockAuth();
        when(aiSummaryService.askRecords(eq(AUTH_USER_ID), any())).thenReturn(new AskRecordsResponse(
                "Allergies?", "ALLERGY_QUERY", "None recorded.", "0 found", "Note",
                true, false, "EVIDENCE_RETRIEVAL", null, List.of(), List.of(), List.of(), "Disclaimer", LocalDate.now()
        ));
        mockMvc.perform(post("/api/v1/ai-summary/ask")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"familyMemberScope\":\"ALL\",\"question\":\"Allergies?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uncertainOrMissing").value(true));
    }
}
