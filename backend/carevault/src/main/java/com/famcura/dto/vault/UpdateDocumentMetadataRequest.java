package com.famcura.dto.vault;

import com.famcura.entity.DocumentCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Editable metadata payload for an existing medical document.
 * Ownership ({@code userId}) is never accepted from the client.
 */
public record UpdateDocumentMetadataRequest(
        @NotBlank(message = "Document title is required")
        @Size(min = 2, max = 200, message = "Document title must be between 2 and 200 characters")
        String title,

        Long familyMemberId,

        Boolean assignToSelf,

        @NotNull(message = "Document category is required")
        DocumentCategory category,

        @Size(max = 150, message = "Doctor name must not exceed 150 characters")
        String doctorName,

        @Size(max = 180, message = "Hospital or laboratory name must not exceed 180 characters")
        String facilityName,

        @PastOrPresent(message = "Document date cannot be in the future")
        LocalDate documentDate,

        @Size(max = 500, message = "Diagnosis must not exceed 500 characters")
        String diagnosis,

        @Size(max = 5000, message = "Notes must not exceed 5000 characters")
        String notes,

        @Size(max = 500, message = "Tags must not exceed 500 characters")
        String tags
) {
}
