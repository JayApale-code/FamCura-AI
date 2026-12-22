package com.famcura.dto.settings;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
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
        String phoneNumber,

        @Size(max = 150000, message = "Profile image is too large. Please upload a smaller image.")
        @Pattern(
                regexp = "^$|^(https?://|/).+$|^data:image/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$",
                message = "Profile image must be a JPEG, PNG, or WebP upload or an http(s)/relative URL"
        )
        String profileImageUrl
) {
}
