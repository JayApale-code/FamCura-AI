package com.famcura.dto.family;

import com.famcura.entity.BloodGroup;
import com.famcura.entity.Gender;
import com.famcura.entity.Relationship;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Request payload for creating or updating a family member profile.
 *
 * Notice there is NO {@code userId} field here. Ownership is always derived
 * from the authenticated JWT principal on the server—never trusted from the client.
 */
public record FamilyMemberRequest(
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 120, message = "Full name must be between 2 and 120 characters")
        String fullName,

        @NotNull(message = "Relationship is required")
        Relationship relationship,

        @PastOrPresent(message = "Date of birth cannot be in the future")
        LocalDate dateOfBirth,

        Gender gender,

        BloodGroup bloodGroup,

        @Size(max = 30, message = "Phone number must not exceed 30 characters")
        String phoneNumber,

        @Email(message = "Please provide a valid email address")
        @Size(max = 180, message = "Email must not exceed 180 characters")
        String email,

        @Size(max = 150000, message = "Profile image is too large. Please upload a smaller image.")
        @Pattern(
                regexp = "^$|^(https?://|/).+$|^data:image/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$",
                message = "Profile image must be a JPEG, PNG, or WebP upload or an http(s)/relative URL"
        )
        String profileImageUrl,

        @Size(max = 1000, message = "Notes must not exceed 1000 characters")
        String notes,

        Boolean primaryMember
) {
}
