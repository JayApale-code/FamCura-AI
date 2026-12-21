package com.famcura.dto.settings;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Updates basic account profile details. Email, role, and password cannot be
 * changed through this endpoint.
 */
public record UpdateProfileRequest(
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 120, message = "Full name must be between 2 and 120 characters")
        String fullName,

        @Size(max = 30, message = "Phone number must not exceed 30 characters")
        String phoneNumber
) {
}
