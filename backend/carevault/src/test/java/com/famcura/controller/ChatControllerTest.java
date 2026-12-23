package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.chat.ChatDtos.ChatGroupSummaryDto;
import com.famcura.dto.chat.ChatDtos.UnreadCountDto;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.chat.ChatEventBroker;
import com.famcura.service.chat.ChatService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ChatController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class ChatControllerTest {

    private static final Long UID = 11L;
    private static final String EMAIL = "chat@example.com";
    private static final String JWT = "valid.chat.jwt";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ChatService chatService;
    @MockitoBean private ChatEventBroker eventBroker;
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
    void listGroups_unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/chat/groups"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(chatService);
    }

    @Test
    void listGroups_authenticatedReturns200() throws Exception {
        mockAuth();
        when(chatService.listGroupsForUser(UID)).thenReturn(List.of(
                new ChatGroupSummaryDto(10L, "Family Chat", "Private", null, true, false, 2, 1, 3, "Hi!", "Jay", Instant.now(), Instant.now())
        ));
        mockMvc.perform(get("/api/v1/chat/groups").header("Authorization", "Bearer " + JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("Family Chat"))
                .andExpect(jsonPath("$.data[0].unreadCount").value(3));
    }

    @Test
    void unreadCount_authenticatedReturns200() throws Exception {
        mockAuth();
        when(chatService.getTotalUnread(UID)).thenReturn(new UnreadCountDto(4));
        mockMvc.perform(get("/api/v1/chat/unread-count").header("Authorization", "Bearer " + JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalUnread").value(4));
    }
}
