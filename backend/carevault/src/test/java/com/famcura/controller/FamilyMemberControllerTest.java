package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.family.FamilyMemberRequest;
import com.famcura.dto.family.FamilyMemberResponse;
import com.famcura.entity.BloodGroup;
import com.famcura.entity.Gender;
import com.famcura.entity.Relationship;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.family.FamilyMemberService;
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
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FamilyMemberController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class FamilyMemberControllerTest {

    private static final Long AUTH_USER_ID = 7L;
    private static final String AUTH_EMAIL = "asha@example.com";
    private static final String VALID_JWT = "valid.family.jwt";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FamilyMemberService familyMemberService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    private void mockAuthenticatedUser() {
        User user = User.builder()
                .fullName("Asha Rao")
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

    private FamilyMemberResponse sampleResponse(Long id, String fullName, Relationship relationship, boolean primary) {
        return new FamilyMemberResponse(
                id,
                fullName,
                relationship,
                LocalDate.of(1990, 5, 14),
                36,
                Gender.FEMALE,
                BloodGroup.O_POSITIVE,
                "O+",
                "9876543210",
                "member@example.com",
                null,
                "No known allergies",
                primary,
                Instant.now(),
                Instant.now()
        );
    }

    @Test
    void createFamilyMemberReturnsCreatedForAuthenticatedUser() throws Exception {
        mockAuthenticatedUser();
        FamilyMemberResponse response = sampleResponse(101L, "Meera Rao", Relationship.MOTHER, true);
        when(familyMemberService.create(eq(AUTH_USER_ID), any(FamilyMemberRequest.class))).thenReturn(response);

        String payload = """
                {
                  "fullName": "Meera Rao",
                  "relationship": "MOTHER",
                  "dateOfBirth": "1990-05-14",
                  "gender": "FEMALE",
                  "bloodGroup": "O_POSITIVE",
                  "phoneNumber": "9876543210",
                  "email": "member@example.com",
                  "notes": "No known allergies",
                  "primaryMember": true
                }
                """;

        mockMvc.perform(post("/api/v1/family-members")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(101))
                .andExpect(jsonPath("$.data.fullName").value("Meera Rao"))
                .andExpect(jsonPath("$.data.relationship").value("MOTHER"))
                .andExpect(jsonPath("$.data.bloodGroupLabel").value("O+"))
                .andExpect(jsonPath("$.data.primaryMember").value(true));

        ArgumentCaptor<FamilyMemberRequest> captor = ArgumentCaptor.forClass(FamilyMemberRequest.class);
        verify(familyMemberService).create(eq(AUTH_USER_ID), captor.capture());
        assertThat(captor.getValue().fullName()).isEqualTo("Meera Rao");
        assertThat(captor.getValue().relationship()).isEqualTo(Relationship.MOTHER);
        assertThat(captor.getValue().primaryMember()).isTrue();
    }

    @Test
    void listFamilyMembersReturnsMembersForAuthenticatedUser() throws Exception {
        mockAuthenticatedUser();
        List<FamilyMemberResponse> members = List.of(
                sampleResponse(101L, "Asha Rao", Relationship.SELF, true),
                sampleResponse(102L, "Rohan Rao", Relationship.FATHER, false)
        );
        when(familyMemberService.listForUser(AUTH_USER_ID)).thenReturn(members);

        mockMvc.perform(get("/api/v1/family-members")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(101))
                .andExpect(jsonPath("$.data[0].fullName").value("Asha Rao"))
                .andExpect(jsonPath("$.data[1].id").value(102))
                .andExpect(jsonPath("$.data[1].relationship").value("FATHER"));

        verify(familyMemberService).listForUser(AUTH_USER_ID);
    }

    @Test
    void getFamilyMemberByIdReturnsMemberForAuthenticatedUser() throws Exception {
        mockAuthenticatedUser();
        FamilyMemberResponse response = sampleResponse(101L, "Meera Rao", Relationship.MOTHER, true);
        when(familyMemberService.getById(AUTH_USER_ID, 101L)).thenReturn(response);

        mockMvc.perform(get("/api/v1/family-members/101")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(101))
                .andExpect(jsonPath("$.data.fullName").value("Meera Rao"));

        verify(familyMemberService).getById(AUTH_USER_ID, 101L);
    }

    @Test
    void updateFamilyMemberReturnsUpdatedMemberForAuthenticatedUser() throws Exception {
        mockAuthenticatedUser();
        FamilyMemberResponse updated = sampleResponse(101L, "Meera K. Rao", Relationship.MOTHER, false);
        when(familyMemberService.update(eq(AUTH_USER_ID), eq(101L), any(FamilyMemberRequest.class)))
                .thenReturn(updated);

        String payload = """
                {
                  "fullName": "Meera K. Rao",
                  "relationship": "MOTHER",
                  "dateOfBirth": "1990-05-14",
                  "gender": "FEMALE",
                  "bloodGroup": "O_POSITIVE",
                  "primaryMember": false
                }
                """;

        mockMvc.perform(put("/api/v1/family-members/101")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(101))
                .andExpect(jsonPath("$.data.fullName").value("Meera K. Rao"))
                .andExpect(jsonPath("$.data.primaryMember").value(false));

        ArgumentCaptor<FamilyMemberRequest> captor = ArgumentCaptor.forClass(FamilyMemberRequest.class);
        verify(familyMemberService).update(eq(AUTH_USER_ID), eq(101L), captor.capture());
        assertThat(captor.getValue().fullName()).isEqualTo("Meera K. Rao");
    }

    @Test
    void deleteFamilyMemberReturnsOkForAuthenticatedUser() throws Exception {
        mockAuthenticatedUser();

        mockMvc.perform(delete("/api/v1/family-members/101")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Family member deleted successfully"));

        verify(familyMemberService).delete(AUTH_USER_ID, 101L);
    }

    @Test
    void createFamilyMemberReturnsValidationErrorsForInvalidPayload() throws Exception {
        mockAuthenticatedUser();

        String invalidPayload = """
                {
                  "fullName": "A",
                  "dateOfBirth": "2099-01-01",
                  "email": "not-an-email",
                  "profileImageUrl": "ftp://invalid.example.com/pic.png"
                }
                """;

        mockMvc.perform(post("/api/v1/family-members")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.fullName").exists())
                .andExpect(jsonPath("$.errors.relationship").exists())
                .andExpect(jsonPath("$.errors.dateOfBirth").exists())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.profileImageUrl").exists());

        verifyNoInteractions(familyMemberService);
    }

    @Test
    void updateFamilyMemberReturnsValidationErrorsForInvalidPayload() throws Exception {
        mockAuthenticatedUser();

        String invalidPayload = """
                {
                  "fullName": ""
                }
                """;

        mockMvc.perform(put("/api/v1/family-members/101")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.fullName").exists())
                .andExpect(jsonPath("$.errors.relationship").exists());

        verifyNoInteractions(familyMemberService);
    }

    @Test
    void allFamilyMemberEndpointsRequireAuthentication() throws Exception {
        String validPayload = """
                {
                  "fullName": "Meera Rao",
                  "relationship": "MOTHER"
                }
                """;

        mockMvc.perform(post("/api/v1/family-members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(get("/api/v1/family-members"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(get("/api/v1/family-members/101"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(put("/api/v1/family-members/101")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(delete("/api/v1/family-members/101"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        verifyNoInteractions(familyMemberService);
    }

    @Test
    void accessingAnotherUsersFamilyMemberReturnsNotFound() throws Exception {
        mockAuthenticatedUser();
        Long otherUsersMemberId = 999L;

        when(familyMemberService.getById(AUTH_USER_ID, otherUsersMemberId))
                .thenThrow(new ResourceNotFoundException("Family member not found"));
        when(familyMemberService.update(eq(AUTH_USER_ID), eq(otherUsersMemberId), any(FamilyMemberRequest.class)))
                .thenThrow(new ResourceNotFoundException("Family member not found"));
        doThrow(new ResourceNotFoundException("Family member not found"))
                .when(familyMemberService).delete(AUTH_USER_ID, otherUsersMemberId);

        mockMvc.perform(get("/api/v1/family-members/{id}", otherUsersMemberId)
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Family member not found"));

        String updatePayload = """
                {
                  "fullName": "Attempted Override",
                  "relationship": "OTHER"
                }
                """;
        mockMvc.perform(put("/api/v1/family-members/{id}", otherUsersMemberId)
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Family member not found"));

        mockMvc.perform(delete("/api/v1/family-members/{id}", otherUsersMemberId)
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Family member not found"));
    }

    @Test
    void createUsesAuthenticatedPrincipalAndIgnoresClientSuppliedUserId() throws Exception {
        mockAuthenticatedUser();
        when(familyMemberService.create(eq(AUTH_USER_ID), any(FamilyMemberRequest.class)))
                .thenReturn(sampleResponse(105L, "Kiran Rao", Relationship.SON, false));

        String payloadWithSpoofedUserId = """
                {
                  "userId": 9999,
                  "fullName": "Kiran Rao",
                  "relationship": "SON"
                }
                """;

        mockMvc.perform(post("/api/v1/family-members")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadWithSpoofedUserId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(105));

        verify(familyMemberService).create(eq(AUTH_USER_ID), any(FamilyMemberRequest.class));
    }

    @Test
    void createAcceptsBase64RasterPhotoAndRejectsSvgDataUrl() throws Exception {
        mockAuthenticatedUser();
        String validDataUrl = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB";
        when(familyMemberService.create(eq(AUTH_USER_ID), any(FamilyMemberRequest.class)))
                .thenReturn(sampleResponse(106L, "Anita Rao", Relationship.MOTHER, false));

        mockMvc.perform(post("/api/v1/family-members")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Anita Rao",
                                  "relationship": "MOTHER",
                                  "profileImageUrl": "%s"
                                }
                                """.formatted(validDataUrl)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(post("/api/v1/family-members")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Anita Rao",
                                  "relationship": "MOTHER",
                                  "profileImageUrl": "data:image/svg+xml;base64,PHN2Zz48L3N2Zz4="
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.profileImageUrl").exists());
    }
}
