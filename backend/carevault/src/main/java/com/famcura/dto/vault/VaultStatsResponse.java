package com.famcura.dto.vault;

import java.util.List;

/**
 * Real database-backed summary statistics for the Medical Vault dashboard.
 */
public record VaultStatsResponse(
        long totalDocuments,
        long totalPrescriptions,
        long totalLabReports,
        long totalImagingReports,
        long totalHospitalRecords,
        long familyMembersWithRecords,
        long myRecordsCount,
        long recentlyAddedCount,
        long maxUploadSizeBytes,
        boolean aiConfigured,
        List<MemberDocumentCount> memberCounts,
        List<MedicalDocumentResponse> recentActivity
) {
    public record MemberDocumentCount(
            Long familyMemberId,
            String fullName,
            String relationship,
            String profileImageUrl,
            long documentCount
    ) {
    }
}
