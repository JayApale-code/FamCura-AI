package com.famcura.dto.auth;

import jakarta.validation.constraints.NotBlank;

/**
 * Payload for {@code POST /api/v1/auth/refresh} and {@code POST /api/v1/auth/logout}.
 */
public record RefreshTokenRequest(
        @NotBlank(message = "Refresh token is required")
        String refreshToken
) {
}
