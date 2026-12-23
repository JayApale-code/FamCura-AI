package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.emergency.EmergencyCardDtos.CardTokenSummary;
import com.famcura.dto.emergency.EmergencyCardDtos.EmergencyCardDetailResponse;
import com.famcura.dto.emergency.EmergencyCardDtos.PublicEmergencyCardResponse;
import com.famcura.dto.emergency.EmergencyCardDtos.UpdateEmergencyCardRequest;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.emergency.EmergencyCardService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST endpoints for Emergency Health Cards:
 * - Authenticated owner endpoints under {@code /api/v1/emergency-cards/**}
 * - Public read-only QR scan endpoint at {@code /api/v1/emergency/public/{token}}
 */
@RestController
@RequiredArgsConstructor
public class EmergencyCardController {

    private final EmergencyCardService emergencyCardService;

    @GetMapping("/api/v1/emergency-cards")
    public ResponseEntity<ApiResponse<List<CardTokenSummary>>> listTokens(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Emergency card tokens retrieved",
                emergencyCardService.listOrCreateForUser(currentUser.getId())
        ));
    }

    @GetMapping("/api/v1/emergency-cards/member/{memberId}")
    public ResponseEntity<ApiResponse<EmergencyCardDetailResponse>> getDetail(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long memberId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Emergency health card retrieved",
                emergencyCardService.getDetail(currentUser.getId(), memberId)
        ));
    }

    @PutMapping("/api/v1/emergency-cards/member/{memberId}")
    public ResponseEntity<ApiResponse<EmergencyCardDetailResponse>> update(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long memberId,
            @Valid @RequestBody UpdateEmergencyCardRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Emergency health card updated",
                emergencyCardService.update(currentUser.getId(), memberId, request)
        ));
    }

    @PostMapping("/api/v1/emergency-cards/member/{memberId}/regenerate")
    public ResponseEntity<ApiResponse<EmergencyCardDetailResponse>> regenerate(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long memberId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "New QR code link generated; previous QR code revoked",
                emergencyCardService.regenerate(currentUser.getId(), memberId)
        ));
    }

    @PatchMapping("/api/v1/emergency-cards/member/{memberId}/toggle")
    public ResponseEntity<ApiResponse<EmergencyCardDetailResponse>> toggle(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long memberId,
            @RequestParam("enabled") boolean enabled
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                enabled ? "Emergency QR card enabled" : "Emergency QR card revoked",
                emergencyCardService.toggle(currentUser.getId(), memberId, enabled)
        ));
    }

    /**
     * Public read-only SOS endpoint scanned from a family member's QR code.
     * Permitted without JWT in {@link com.famcura.config.SecurityConfig}.
     * Never cached publicly so revocations take effect immediately.
     */
    @GetMapping("/api/v1/emergency/public/{token}")
    public ResponseEntity<ApiResponse<PublicEmergencyCardResponse>> getPublic(
            @PathVariable String token
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Robots-Tag", "noindex, nofollow")
                .body(ApiResponse.ok(
                        "Emergency health snapshot retrieved",
                        emergencyCardService.getPublicByToken(token)
                ));
    }
}
