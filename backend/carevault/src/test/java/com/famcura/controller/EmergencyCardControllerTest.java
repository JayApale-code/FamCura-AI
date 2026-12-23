package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.emergency.EmergencyCardDtos.CardTokenSummary;
import com.famcura.dto.emergency.EmergencyCardDtos.PublicEmergencyCardResponse;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.emergency.EmergencyCardService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EmergencyCardController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class EmergencyCardControllerTest {

    private static final Long UID = 5L;
    private static final String EMAIL = "sos@example.com";
    private static final String JWT = "valid.sos.jwt";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private EmergencyCardService emergencyCardService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    private void mockAuth() {
        User u = User.builder().fullName("Jay").email(EMAIL).passwordHash("h").role(Role.USER).enabled(true).build();
        u.setId(UID);
        when(jwtService.extractEmail(JWT)).thenReturn(EMAIL);
        when(customUserDetailsService.loadUserByUsername(EMAIL)).thenReturn(new CustomUserDetails(u));
        when(jwtService.isTokenValid(eq(JWT), any())).thenReturn(true);
    }

    @Test
    void listTokens_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/emergency-cards"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(emergencyCardService);
    }

    @Test
    void listTokens_authenticatedReturns200() throws Exception {
        mockAuth();
        when(emergencyCardService.listOrCreateForUser(UID)).thenReturn(List.of(
                new CardTokenSummary(10L, "AbCdEfGhIjKlMnOpQrStUvWx", true, 2L, Instant.now())
        ));
        mockMvc.perform(get("/api/v1/emergency-cards").header("Authorization", "Bearer " + JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].shareToken").value("AbCdEfGhIjKlMnOpQrStUvWx"));
    }

    @Test
    void publicCard_accessibleWithoutJwt() throws Exception {
        when(emergencyCardService.getPublicByToken("AbCdEfGhIjKlMnOpQrStUvWx")).thenReturn(
                new PublicEmergencyCardResponse(
                        "Jay Apale", "SELF", 22, null, "MALE", "O+",
                        null, "+91 9876543210", "Penicillin allergy",
                        "Rohan", "Brother", "+91 9000011111",
                        List.of(), List.of(), List.of(),
                        Instant.now(), EmergencyCardService.EMERGENCY_DISCLAIMER
                )
        );
        mockMvc.perform(get("/api/v1/emergency/public/AbCdEfGhIjKlMnOpQrStUvWx"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(jsonPath("$.data.bloodGroupLabel").value("O+"))
                .andExpect(jsonPath("$.data.fullName").value("Jay Apale"));
    }
}
