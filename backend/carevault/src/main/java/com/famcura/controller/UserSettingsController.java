package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.settings.ChangePasswordRequest;
import com.famcura.dto.settings.UpdatePreferencesRequest;
import com.famcura.dto.settings.UpdateProfileRequest;
import com.famcura.dto.settings.UserSettingsResponse;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.settings.UserSettingsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for the authenticated user's profile and application settings
 * (notification, theme, and privacy preferences).
 *
 * All endpoints require JWT authentication via {@link com.famcura.config.SecurityConfig}.
 * The target user is always derived from {@link CustomUserDetails#getId()}.
 */
@RestController
@RequestMapping("/api/v1/settings")
@RequiredArgsConstructor
public class UserSettingsController {

    private final UserSettingsService userSettingsService;

    @GetMapping
    public ResponseEntity<ApiResponse<UserSettingsResponse>> getSettings(
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        UserSettingsResponse settings = userSettingsService.getSettings(currentUser.getId());
        return ResponseEntity.ok(ApiResponse.ok("Settings retrieved successfully", settings));
    }

    @PutMapping("/profile")
    public ResponseEntity<ApiResponse<UserSettingsResponse>> updateProfile(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody UpdateProfileRequest request) {
        UserSettingsResponse settings = userSettingsService.updateProfile(currentUser.getId(), request);
        return ResponseEntity.ok(ApiResponse.ok("Profile updated successfully", settings));
    }

    @PutMapping("/preferences")
    public ResponseEntity<ApiResponse<UserSettingsResponse>> updatePreferences(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody UpdatePreferencesRequest request) {
        UserSettingsResponse settings = userSettingsService.updatePreferences(currentUser.getId(), request);
        return ResponseEntity.ok(ApiResponse.ok("Preferences updated successfully", settings));
    }

    @PutMapping("/password")
    public ResponseEntity<ApiResponse<Void>> changePassword(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody ChangePasswordRequest request) {
        userSettingsService.changePassword(currentUser.getId(), request);
        return ResponseEntity.ok(ApiResponse.ok(
                "Password changed successfully. Please sign in again with your new password.",
                null
        ));
    }
}
