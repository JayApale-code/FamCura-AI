package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.auth.AuthResponse;
import com.famcura.dto.auth.LoginRequest;
import com.famcura.dto.auth.RefreshTokenRequest;
import com.famcura.dto.auth.RegisterRequest;
import com.famcura.dto.auth.UserSummaryDto;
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
 * REST endpoints for authentication and HttpOnly cookie-backed session lifecycle.
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final AuthCookieHelper authCookieHelper;

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthResponse>> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        AuthService.AuthSessionResult result = authService.register(
                request, httpRequest.getHeader("User-Agent")
        );
        authCookieHelper.writeRefreshCookie(
                httpResponse, result.rawRefreshToken(), result.rememberMe(), result.cookieMaxAgeSeconds()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Account created successfully", result.response()));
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

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserSummaryDto>> me(@AuthenticationPrincipal CustomUserDetails currentUser) {
        UserSummaryDto user = authService.getCurrentUser(currentUser.getId());
        return ResponseEntity.ok(ApiResponse.ok("Profile loaded successfully", user));
    }
}
