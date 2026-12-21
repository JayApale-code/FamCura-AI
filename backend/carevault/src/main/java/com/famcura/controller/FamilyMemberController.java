package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.family.FamilyMemberRequest;
import com.famcura.dto.family.FamilyMemberResponse;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.family.FamilyMemberService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST endpoints for managing the authenticated user's family member profiles.
 *
 * All endpoints require JWT authentication via {@link com.famcura.config.SecurityConfig}.
 * Ownership is always derived from {@link CustomUserDetails#getId()}.
 */
@RestController
@RequestMapping("/api/v1/family-members")
@RequiredArgsConstructor
public class FamilyMemberController {

    private final FamilyMemberService familyMemberService;

    @PostMapping
    public ResponseEntity<ApiResponse<FamilyMemberResponse>> create(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody FamilyMemberRequest request) {
        FamilyMemberResponse created = familyMemberService.create(currentUser.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Family member created successfully", created));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<FamilyMemberResponse>>> list(
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        List<FamilyMemberResponse> members = familyMemberService.listForUser(currentUser.getId());
        return ResponseEntity.ok(ApiResponse.ok("Family members retrieved successfully", members));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<FamilyMemberResponse>> getById(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id) {
        FamilyMemberResponse member = familyMemberService.getById(currentUser.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Family member retrieved successfully", member));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<FamilyMemberResponse>> update(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @Valid @RequestBody FamilyMemberRequest request) {
        FamilyMemberResponse updated = familyMemberService.update(currentUser.getId(), id, request);
        return ResponseEntity.ok(ApiResponse.ok("Family member updated successfully", updated));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id) {
        familyMemberService.delete(currentUser.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Family member deleted successfully", null));
    }
}
