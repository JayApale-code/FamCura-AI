package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.auth.AuthResponse;
import com.famcura.dto.auth.OtpDispatchResponse;
import com.famcura.dto.auth.UserSummaryDto;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.security.AuthCookieHelper;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.auth.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, AuthCookieHelper.class})
@EnableConfigurationProperties(AppProperties.class)
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Test
    void registerReturnsAcceptedAndDispatchesOtp() throws Exception {
        when(authService.register(any(), any()))
                .thenReturn(new OtpDispatchResponse("asha@example.com", 300, 60));

        String payload = """
                {
                  "fullName": "Asha Rao",
                  "email": "asha@example.com",
                  "password": "StrongPassword1",
                  "confirmPassword": "StrongPassword1",
                  "acceptTerms": true
                }
                """;

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value("asha@example.com"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(300));
    }

    @Test
    void registerReturnsValidationErrorsForWeakPasswordAndMissingTerms() throws Exception {
        String payload = """
                {
                  "fullName": "A",
                  "email": "not-an-email",
                  "password": "weak",
                  "confirmPassword": "",
                  "acceptTerms": false
                }
                """;

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.fullName").exists())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(jsonPath("$.errors.acceptTerms").exists());
    }

    @Test
    void verifyEmailSetsHttpOnlyCookieAndReturnsAccessTokenOnly() throws Exception {
        UserSummaryDto summary = new UserSummaryDto(
                1L, "Asha Rao", "asha@example.com", null, null, "USER", true, Instant.now()
        );
        AuthResponse body = AuthResponse.bearerCookie("access-jwt", 900, true, summary);
        when(authService.verifyEmail(any(), any()))
                .thenReturn(new AuthService.AuthSessionResult(body, "raw-refresh-secret", true, 2_592_000L));

        String payload = """
                {
                  "email": "asha@example.com",
                  "otp": "123456",
                  "rememberMe": true
                }
                """;

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=2592000")))
                .andExpect(jsonPath("$.data.accessToken").value("access-jwt"))
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist());
    }

    @Test
    void meRequiresValidBearerJwt() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized());

        User user = User.builder()
                .fullName("Asha Rao")
                .email("asha@example.com")
                .passwordHash("hashed")
                .role(Role.USER)
                .enabled(true)
                .build();
        user.setId(7L);
        CustomUserDetails principal = new CustomUserDetails(user);
        UserSummaryDto summary = new UserSummaryDto(
                7L, "Asha Rao", "asha@example.com", null, null, "USER", true, Instant.now()
        );

        when(jwtService.extractEmail("valid.jwt")).thenReturn("asha@example.com");
        when(customUserDetailsService.loadUserByUsername("asha@example.com")).thenReturn(principal);
        when(jwtService.isTokenValid("valid.jwt", "asha@example.com")).thenReturn(true);
        when(authService.getCurrentUser(7L)).thenReturn(summary);

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer valid.jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(7));
    }

    @Test
    void logoutAllRequiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout-all"))
                .andExpect(status().isUnauthorized());
    }
}
