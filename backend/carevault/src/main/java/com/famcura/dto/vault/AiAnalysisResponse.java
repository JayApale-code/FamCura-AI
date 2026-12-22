package com.famcura.dto.vault;

import com.famcura.entity.DocumentProcessingStatus;

import java.time.Instant;

/**
 * Response returned after an explicit user request to analyze a document with AI.
 */
public record AiAnalysisResponse(
        DocumentProcessingStatus status,
        boolean aiConfigured,
        String message,
        String disclaimer,
        String modelUsed,
        Instant analyzedAt,
        MedicalDocumentResponse document
) {
}
