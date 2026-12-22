package com.famcura.dto.auth;

import com.famcura.entity.User;

import java.time.Instant;

/**
 * Safe public user representation (never exposes {@code passwordHash}).
 */
public record UserSummaryDto(
        Long id,
        String fullName,
        String email,
        String phoneNumber,
        String profileImageUrl,
        String role,
        boolean emailVerified,
        Instant createdAt
) {
    public static UserSummaryDto from(User user) {
        return new UserSummaryDto(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.getProfileImageUrl(),
                user.getRole().name(),
                user.isEmailVerified(),
                user.getCreatedAt()
        );
    }
}
