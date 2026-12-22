package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.vault.AiAnalysisResponse;
import com.famcura.dto.vault.ConfirmAiExtractionRequest;
import com.famcura.dto.vault.LabComparisonSeries;
import com.famcura.dto.vault.MedicalDocumentResponse;
import com.famcura.dto.vault.UpdateDocumentMetadataRequest;
import com.famcura.dto.vault.VaultPageResponse;
import com.famcura.dto.vault.VaultStatsResponse;
import com.famcura.dto.vault.VaultTimelineGroup;
import com.famcura.entity.DocumentCategory;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.vault.MedicalVaultService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * REST endpoints for the FamCura AI Medical Vault module.
 * All endpoints require JWT authentication via {@link com.famcura.config.SecurityConfig}.
 * Ownership is always derived from {@link CustomUserDetails#getId()}.
 */
@RestController
@RequestMapping("/api/v1/medical-vault")
@RequiredArgsConstructor
public class MedicalVaultController {

    private final MedicalVaultService medicalVaultService;

    @PostMapping(value = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<MedicalDocumentResponse>> upload(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "familyMemberId", required = false) Long familyMemberId,
            @RequestParam(value = "category", required = false) DocumentCategory category,
            @RequestParam(value = "doctorName", required = false) String doctorName,
            @RequestParam(value = "facilityName", required = false) String facilityName,
            @RequestParam(value = "documentDate", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate documentDate,
            @RequestParam(value = "diagnosis", required = false) String diagnosis,
            @RequestParam(value = "notes", required = false) String notes,
            @RequestParam(value = "tags", required = false) String tags,
            @RequestParam(value = "allowDuplicate", defaultValue = "false") boolean allowDuplicate
    ) {
        MedicalDocumentResponse created = medicalVaultService.upload(
                currentUser.getId(),
                file,
                title,
                familyMemberId,
                category,
                doctorName,
                facilityName,
                documentDate,
                diagnosis,
                notes,
                tags,
                allowDuplicate
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Medical document uploaded securely", created));
    }

    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<VaultStatsResponse>> stats(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medical vault statistics retrieved",
                medicalVaultService.getStats(currentUser.getId())
        ));
    }

    @GetMapping("/documents")
    public ResponseEntity<ApiResponse<VaultPageResponse<MedicalDocumentResponse>>> listAndSearch(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "category", required = false) DocumentCategory category,
            @RequestParam(value = "group", required = false) String group,
            @RequestParam(value = "familyMemberScope", required = false) String familyMemberScope,
            @RequestParam(value = "dateFrom", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(value = "dateTo", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(value = "tag", required = false) String tag,
            @RequestParam(value = "sort", defaultValue = "newest") String sort,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "12") int size
    ) {
        VaultPageResponse<MedicalDocumentResponse> result = medicalVaultService.searchDocuments(
                currentUser.getId(),
                q,
                category,
                group,
                familyMemberScope,
                dateFrom,
                dateTo,
                tag,
                sort,
                page,
                size
        );
        return ResponseEntity.ok(ApiResponse.ok("Medical documents retrieved", result));
    }

    @GetMapping("/documents/{id}")
    public ResponseEntity<ApiResponse<MedicalDocumentResponse>> getById(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medical document retrieved",
                medicalVaultService.getById(currentUser.getId(), id)
        ));
    }

    @PutMapping("/documents/{id}")
    public ResponseEntity<ApiResponse<MedicalDocumentResponse>> updateMetadata(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @Valid @RequestBody UpdateDocumentMetadataRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Document details updated successfully",
                medicalVaultService.updateMetadata(currentUser.getId(), id, request)
        ));
    }

    @GetMapping("/documents/{id}/preview")
    public ResponseEntity<Resource> preview(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return buildBinaryResponse(medicalVaultService.loadDocumentResource(currentUser.getId(), id, false), false);
    }

    @GetMapping("/documents/{id}/download")
    public ResponseEntity<Resource> download(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return buildBinaryResponse(medicalVaultService.loadDocumentResource(currentUser.getId(), id, true), true);
    }

    @DeleteMapping("/documents/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        medicalVaultService.delete(currentUser.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Medical document deleted successfully", null));
    }

    @GetMapping("/timeline")
    public ResponseEntity<ApiResponse<List<VaultTimelineGroup>>> timeline(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "familyMemberScope", required = false) String familyMemberScope
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medical timeline retrieved",
                medicalVaultService.getTimeline(currentUser.getId(), familyMemberScope)
        ));
    }

    @GetMapping("/lab-comparisons")
    public ResponseEntity<ApiResponse<List<LabComparisonSeries>>> labComparisons(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "familyMemberScope", required = false) String familyMemberScope
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Compatible lab comparisons retrieved",
                medicalVaultService.getLabComparisons(currentUser.getId(), familyMemberScope)
        ));
    }

    @PostMapping("/documents/{id}/analyze")
    public ResponseEntity<ApiResponse<AiAnalysisResponse>> analyzeWithAi(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        AiAnalysisResponse response = medicalVaultService.analyzeWithAi(currentUser.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok(response.message(), response));
    }

    @PostMapping("/documents/{id}/confirm-ai")
    public ResponseEntity<ApiResponse<MedicalDocumentResponse>> confirmAiExtraction(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @Valid @RequestBody ConfirmAiExtractionRequest request
    ) {
        MedicalDocumentResponse response = medicalVaultService.confirmAiExtraction(
                currentUser.getId(),
                id,
                request
        );
        return ResponseEntity.ok(ApiResponse.ok("Verified medical information saved", response));
    }

    private ResponseEntity<Resource> buildBinaryResponse(
            MedicalVaultService.LoadedDocument loaded,
            boolean asAttachment
    ) {
        ContentDisposition disposition = (asAttachment ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(loaded.filename(), StandardCharsets.UTF_8)
                .build();

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(loaded.contentType()))
                .contentLength(loaded.fileSizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store, max-age=0")
                .body(loaded.resource());
    }
}
