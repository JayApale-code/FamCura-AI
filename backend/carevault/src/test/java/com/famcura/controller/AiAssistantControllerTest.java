package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.assistant.AiAssistantDtos;
import com.famcura.dto.assistant.AiAssistantDtos.ExecuteActionResponse;
import com.famcura.dto.assistant.AiAssistantDtos.MemberOption;
import com.famcura.dto.assistant.AiAssistantDtos.ParseResponse;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.assistant.AiAssistantActionService;
import com.famcura.service.assistant.AiHelpingHandParserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AiAssistantController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class AiAssistantControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AiHelpingHandParserService parserService;
    @MockitoBean
    private AiAssistantActionService actionService;
    @MockitoBean
    private JwtService jwtService;
    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    private void mockAuth() {
        User user = User.builder()
                .fullName("Jay Apale")
                .email("jay@example.com")
                .passwordHash("hashed")
                .role(Role.USER)
                .enabled(true)
                .build();
        user.setId(1L);
        when(jwtService.extractEmail("valid.jwt")).thenReturn("jay@example.com");
        when(customUserDetailsService.loadUserByUsername("jay@example.com")).thenReturn(new CustomUserDetails(user));
        when(jwtService.isTokenValid("valid.jwt", "jay@example.com")).thenReturn(true);
    }

    @Test
    void assistantEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/assistant/members")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/assistant/parse")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Add my sister Priya\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/assistant/confirm/family-member")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void parseAndConfirmFamilyMemberWithJwtSucceed() throws Exception {
        mockAuth();
        when(parserService.parse(eq(1L), any())).thenReturn(new ParseResponse(
                false, "RULE_BASED", AiAssistantDtos.ACTION_FAMILY_CREATE, "Family Management",
                true, "Ready to confirm", Map.of("fullName", "Priya"),
                List.of(), List.of(), List.of(),
                List.of(new MemberOption(1L, "Jay Apale", "SELF", true))
        ));

        mockMvc.perform(post("/api/v1/assistant/parse")
                        .header("Authorization", "Bearer valid.jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Add my sister named Priya\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.action").value("family_member.create"));

        when(actionService.executeCreateFamilyMember(eq(1L), any())).thenReturn(
                new ExecuteActionResponse(
                        AiAssistantDtos.ACTION_FAMILY_CREATE, "Family Management",
                        15L, "Added Priya to your family circle.", Map.of("id", 15L)
                )
        );

        String confirmJson = """
                {
                  "requestId": "req-123",
                  "payload": {
                    "fullName": "Priya",
                    "relationship": "OTHER"
                  }
                }
                """;
        mockMvc.perform(post("/api/v1/assistant/confirm/family-member")
                        .header("Authorization", "Bearer valid.jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.recordId").value(15));
    }
}
