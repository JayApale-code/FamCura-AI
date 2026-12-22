package com.famcura.dto.vault;

import java.util.List;

/**
 * Chronological grouping of medical documents by year and month.
 */
public record VaultTimelineGroup(
        String yearMonth,
        String label,
        List<MedicalDocumentResponse> documents
) {
}
