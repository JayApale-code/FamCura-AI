package com.famcura.dto.auth;

/**
 * Response returned after successful verification, login, or token refresh.
 *
 * The rotating refresh token is delivered via an HttpOnly, SameSite cookie
 * ({@code famcura_refresh}) so persistent credentials are never stored in
 * browser {@code localStorage}.
 */
public record AuthResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresInSeconds,
        boolean rememberMe,
        UserSummaryDto user
) {
    public static AuthResponse bearerCookie(
            String accessToken,
            long expiresInSeconds,
            boolean rememberMe,
            UserSummaryDto user
    ) {
        return new AuthResponse(accessToken, null, "Bearer", expiresInSeconds, rememberMe, user);
    }

    public static AuthResponse bearer(
            String accessToken,
            String refreshToken,
            long expiresInSeconds,
            UserSummaryDto user
    ) {
        return new AuthResponse(accessToken, refreshToken, "Bearer", expiresInSeconds, false, user);
    }
}
