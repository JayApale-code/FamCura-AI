package com.famcura.dto.vault;

import com.famcura.entity.DocumentCategory;
import com.famcura.entity.DocumentProcessingStatus;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.MedicalDocument;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/**
 * Safe API projection for a {@link MedicalDocument}.
 * Intentionally omits internal {@code storageKey} paths.
 */
public record MedicalDocumentResponse(
        Long id,
        Long familyMemberId,
        String familyMemberName,
        String familyMemberRelationship,
        String familyMemberImageUrl,
        String title,
        String originalFilename,
        String contentType,
        long fileSizeBytes,
        DocumentCategory category,
        String categoryLabel,
        String categoryGroup,
        String doctorName,
        String facilityName,
        LocalDate documentDate,
        String diagnosis,
        String notes,
        List<String> tags,
        DocumentProcessingStatus processingStatus,
        String aiSummary,
        String aiExtractedJson,
        String verifiedExtractedJson,
        String aiModelUsed,
        Instant aiAnalyzedAt,
        Instant userVerifiedAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static MedicalDocumentResponse from(MedicalDocument doc) {
        FamilyMember member = doc.getFamilyMember();
        DocumentCategory cat = doc.getCategory() == null ? DocumentCategory.OTHER : doc.getCategory();
        List<String> tagList = !StringUtils.hasText(doc.getTags())
                ? List.of()
                : Arrays.stream(doc.getTags().split(","))
                        .map(String::trim)
                        .filter(StringUtils::hasText)
                        .toList();

        return new MedicalDocumentResponse(
                doc.getId(),
                member == null ? null : member.getId(),
                member == null ? "My Medical Records" : member.getFullName(),
                member == null ? "ACCOUNT_HOLDER" : member.getRelationship().name(),
                member == null ? null : member.getProfileImageUrl(),
                doc.getTitle(),
                doc.getOriginalFilename(),
                doc.getContentType(),
                doc.getFileSizeBytes(),
                cat,
                cat.getLabel(),
                cat.getGroup(),
                doc.getDoctorName(),
                doc.getFacilityName(),
                doc.getDocumentDate(),
                doc.getDiagnosis(),
                doc.getNotes(),
                tagList,
                doc.getProcessingStatus(),
                doc.getAiSummary(),
                doc.getAiExtractedJson(),
                doc.getVerifiedExtractedJson(),
                doc.getAiModelUsed(),
                doc.getAiAnalyzedAt(),
                doc.getUserVerifiedAt(),
                doc.getCreatedAt(),
                doc.getUpdatedAt()
        );
    }
}
