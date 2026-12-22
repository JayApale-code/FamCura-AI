package com.famcura.controller;

import com.famcura.config.AppProperties;
import com.famcura.config.SecurityConfig;
import com.famcura.dto.vault.AiAnalysisResponse;
import com.famcura.dto.vault.MedicalDocumentResponse;
import com.famcura.dto.vault.VaultPageResponse;
import com.famcura.dto.vault.VaultStatsResponse;
import com.famcura.entity.DocumentCategory;
import com.famcura.entity.DocumentProcessingStatus;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.CustomUserDetailsService;
import com.famcura.security.JwtAuthenticationFilter;
import com.famcura.security.JwtService;
import com.famcura.service.vault.MedicalVaultService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MedicalVaultController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
@EnableConfigurationProperties(AppProperties.class)
class MedicalVaultControllerTest {

    private static final Long AUTH_USER_ID = 7L;
    private static final String AUTH_EMAIL = "asha@example.com";
    private static final String VALID_JWT = "valid.vault.jwt";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MedicalVaultService medicalVaultService;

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

    private MedicalDocumentResponse sampleDoc(Long id) {
        return new MedicalDocumentResponse(
                id, 101L, "Meera Rao", "MOTHER", null,
                "Annual CBC Report", "cbc.pdf", "application/pdf", 1024L,
                DocumentCategory.BLOOD_TEST_REPORT, "Blood Test Reports", "LAB",
                "Dr. Mehta", "Apollo Lab", LocalDate.of(2026, 4, 1),
                null, "Routine checkup", List.of("blood", "annual"),
                DocumentProcessingStatus.UPLOADED, null, null, null,
                null, null, null, Instant.now(), Instant.now()
        );
    }

    @Test
    void allEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/medical-vault/stats")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/medical-vault/documents")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/medical-vault/documents/1")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/medical-vault/documents/1/download")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/medical-vault/timeline")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/medical-vault/documents/1/analyze")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/medical-vault/documents/1")).andExpect(status().isUnauthorized());
        verifyNoInteractions(medicalVaultService);
    }

    @Test
    void uploadReturnsCreatedAndRejectsUnsupportedFile() throws Exception {
        mockAuthenticatedUser();
        MockMultipartFile file = new MockMultipartFile("file", "cbc.pdf", "application/pdf", "%PDF-1.4".getBytes());

        when(medicalVaultService.upload(eq(AUTH_USER_ID), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn(sampleDoc(11L));

        mockMvc.perform(multipart("/api/v1/medical-vault/documents")
                        .file(file)
                        .param("title", "Annual CBC Report")
                        .param("category", "BLOOD_TEST_REPORT")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(11));

        when(medicalVaultService.upload(eq(AUTH_USER_ID), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenThrow(new BadRequestException("Unsupported file type"));

        mockMvc.perform(multipart("/api/v1/medical-vault/documents")
                        .file(new MockMultipartFile("file", "bad.exe", "application/octet-stream", "MZ".getBytes()))
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void statsAndSearchReturnRealPayloads() throws Exception {
        mockAuthenticatedUser();
        when(medicalVaultService.getStats(AUTH_USER_ID)).thenReturn(
                new VaultStatsResponse(3, 1, 1, 1, 0, 1, 1, 3, 10_485_760L, false, List.of(), List.of(sampleDoc(11L)))
        );
        when(medicalVaultService.searchDocuments(eq(AUTH_USER_ID), any(), any(), any(), any(),
                any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new VaultPageResponse<>(List.of(sampleDoc(11L)), 0, 12, 1, 1));

        mockMvc.perform(get("/api/v1/medical-vault/stats")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalDocuments").value(3))
                .andExpect(jsonPath("$.data.aiConfigured").value(false));

        mockMvc.perform(get("/api/v1/medical-vault/documents")
                        .param("q", "CBC")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].title").value("Annual CBC Report"));
    }

    @Test
    void secureDownloadAndPreviewSetSecurityHeadersAndRejectForeignDocs() throws Exception {
        mockAuthenticatedUser();
        byte[] content = "%PDF-1.4 demo".getBytes();
        when(medicalVaultService.loadDocumentResource(AUTH_USER_ID, 11L, true))
                .thenReturn(new MedicalVaultService.LoadedDocument(
                        new ByteArrayResource(content), "cbc.pdf", "application/pdf", content.length
                ));
        when(medicalVaultService.loadDocumentResource(AUTH_USER_ID, 999L, true))
                .thenThrow(new ResourceNotFoundException("Medical document not found"));

        mockMvc.perform(get("/api/v1/medical-vault/documents/11/download")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "private, no-store, max-age=0"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")));

        mockMvc.perform(get("/api/v1/medical-vault/documents/999/download")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isNotFound());
    }

    @Test
    void updateMetadataDeleteAndAiAnalyzeWorkProperly() throws Exception {
        mockAuthenticatedUser();
        when(medicalVaultService.updateMetadata(eq(AUTH_USER_ID), eq(11L), any()))
                .thenReturn(sampleDoc(11L));
        when(medicalVaultService.analyzeWithAi(AUTH_USER_ID, 11L)).thenReturn(
                new AiAnalysisResponse(
                        DocumentProcessingStatus.AI_UNAVAILABLE, false,
                        "AI analysis is unavailable", "Medical disclaimer",
                        null, null, sampleDoc(11L)
                )
        );
        doThrow(new ResourceNotFoundException("Medical document not found"))
                .when(medicalVaultService).delete(AUTH_USER_ID, 888L);

        mockMvc.perform(put("/api/v1/medical-vault/documents/11")
                        .header("Authorization", "Bearer " + VALID_JWT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Annual CBC Report",
                                  "category": "BLOOD_TEST_REPORT"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(post("/api/v1/medical-vault/documents/11/analyze")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AI_UNAVAILABLE"))
                .andExpect(jsonPath("$.data.aiConfigured").value(false));

        mockMvc.perform(delete("/api/v1/medical-vault/documents/11")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isOk());
        verify(medicalVaultService).delete(AUTH_USER_ID, 11L);

        mockMvc.perform(delete("/api/v1/medical-vault/documents/888")
                        .header("Authorization", "Bearer " + VALID_JWT))
                .andExpect(status().isNotFound());
    }
}
