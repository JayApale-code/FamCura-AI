package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.auth.AuthResponse;
import com.famcura.dto.auth.ForgotPasswordRequest;
import com.famcura.dto.auth.LoginRequest;
import com.famcura.dto.auth.OtpDispatchResponse;
import com.famcura.dto.auth.RefreshTokenRequest;
import com.famcura.dto.auth.RegisterRequest;
import com.famcura.dto.auth.ResendOtpRequest;
import com.famcura.dto.auth.ResetPasswordRequest;
import com.famcura.dto.auth.UserSummaryDto;
import com.famcura.dto.auth.VerifyEmailRequest;
import com.famcura.security.AuthCookieHelper;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.auth.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for authentication, email OTP verification, password reset,
 * and HttpOnly cookie-backed session lifecycle.
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final AuthCookieHelper authCookieHelper;

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<OtpDispatchResponse>> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        OtpDispatchResponse response = authService.register(request, extractClientIp(httpRequest));
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok("Verification code sent to your email address", response));
    }

    @PostMapping("/verify-email")
    public ResponseEntity<ApiResponse<AuthResponse>> verifyEmail(
            @Valid @RequestBody VerifyEmailRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        AuthService.AuthSessionResult result = authService.verifyEmail(
                request, httpRequest.getHeader("User-Agent")
        );
        authCookieHelper.writeRefreshCookie(
                httpResponse, result.rawRefreshToken(), result.rememberMe(), result.cookieMaxAgeSeconds()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Email verified and account activated", result.response()));
    }

    @PostMapping("/resend-otp")
    public ResponseEntity<ApiResponse<OtpDispatchResponse>> resendOtp(
            @Valid @RequestBody ResendOtpRequest request,
            HttpServletRequest httpRequest
    ) {
        OtpDispatchResponse response = authService.resendOtp(request, extractClientIp(httpRequest));
        return ResponseEntity.ok(ApiResponse.ok("If eligible, a new verification code has been sent", response));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        AuthService.AuthSessionResult result = authService.login(
                request, httpRequest.getHeader("User-Agent")
        );
        authCookieHelper.writeRefreshCookie(
                httpResponse, result.rawRefreshToken(), result.rememberMe(), result.cookieMaxAgeSeconds()
        );
        return ResponseEntity.ok(ApiResponse.ok("Signed in successfully", result.response()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(
            @RequestBody(required = false) RefreshTokenRequest body,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        String cookieToken = authCookieHelper.readRefreshCookie(httpRequest);
        String rawToken = StringUtils.hasText(cookieToken)
                ? cookieToken
                : (body != null ? body.refreshToken() : null);

        try {
            AuthService.AuthSessionResult result = authService.refresh(
                    rawToken, httpRequest.getHeader("User-Agent")
            );
            authCookieHelper.writeRefreshCookie(
                    httpResponse, result.rawRefreshToken(), result.rememberMe(), result.cookieMaxAgeSeconds()
            );
            return ResponseEntity.ok(ApiResponse.ok("Session refreshed successfully", result.response()));
        } catch (RuntimeException ex) {
            authCookieHelper.clearRefreshCookie(httpResponse);
            throw ex;
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            @RequestBody(required = false) RefreshTokenRequest body,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        String cookieToken = authCookieHelper.readRefreshCookie(httpRequest);
        String rawToken = StringUtils.hasText(cookieToken)
                ? cookieToken
                : (body != null ? body.refreshToken() : null);
        authService.logout(rawToken);
        authCookieHelper.clearRefreshCookie(httpResponse);
        return ResponseEntity.ok(ApiResponse.ok("Signed out successfully", null));
    }

    @PostMapping("/logout-all")
    public ResponseEntity<ApiResponse<Void>> logoutAll(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletResponse httpResponse
    ) {
        authService.logoutAll(currentUser.getId());
        authCookieHelper.clearRefreshCookie(httpResponse);
        return ResponseEntity.ok(ApiResponse.ok("Signed out from all devices", null));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<OtpDispatchResponse>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        OtpDispatchResponse response = authService.forgotPassword(request, extractClientIp(httpRequest));
        return ResponseEntity.ok(ApiResponse.ok(
                "If an account exists for this email, a password reset code has been sent", response
        ));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request,
            HttpServletResponse httpResponse
    ) {
        authService.resetPassword(request);
        authCookieHelper.clearRefreshCookie(httpResponse);
        return ResponseEntity.ok(ApiResponse.ok("Password reset successfully. Please sign in.", null));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserSummaryDto>> me(@AuthenticationPrincipal CustomUserDetails currentUser) {
        UserSummaryDto user = authService.getCurrentUser(currentUser.getId());
        return ResponseEntity.ok(ApiResponse.ok("Profile loaded successfully", user));
    }

    private String extractClientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
