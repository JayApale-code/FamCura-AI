package com.famcura.dto.vault;

import com.famcura.entity.DocumentCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Explicit user confirmation payload saving reviewed AI-extracted information
 * as verified structured data on the medical record.
 */
public record ConfirmAiExtractionRequest(
        @NotBlank(message = "Verified structured data is required")
        @Size(max = 100000, message = "Structured data payload is too large")
        String verifiedExtractedJson,

        @Size(max = 10000, message = "Summary must not exceed 10000 characters")
        String confirmedSummary,

        Boolean applyMetadataToRecord,

        DocumentCategory category,

        @Size(max = 150, message = "Doctor name must not exceed 150 characters")
        String doctorName,

        @Size(max = 180, message = "Hospital or laboratory name must not exceed 180 characters")
        String facilityName,

        @PastOrPresent(message = "Document date cannot be in the future")
        LocalDate documentDate,

        @Size(max = 500, message = "Diagnosis must not exceed 500 characters")
        String diagnosis
) {
}
