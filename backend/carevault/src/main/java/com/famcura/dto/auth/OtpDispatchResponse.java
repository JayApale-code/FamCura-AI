package com.famcura.dto.auth;

/**
 * Safe response after initiating or resending an email OTP flow.
 * Never exposes the OTP value or reveals whether an email is already registered.
 */
public record OtpDispatchResponse(
        String email,
        int expiresInSeconds,
        int resendCooldownSeconds
) {
}
