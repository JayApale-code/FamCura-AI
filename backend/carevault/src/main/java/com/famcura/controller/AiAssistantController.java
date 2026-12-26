package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.assistant.AiAssistantDtos.ConfirmAppointmentRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ConfirmFamilyRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ConfirmMedicationRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ExecuteActionResponse;
import com.famcura.dto.assistant.AiAssistantDtos.MemberOption;
import com.famcura.dto.assistant.AiAssistantDtos.ParseRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ParseResponse;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.assistant.AiAssistantActionService;
import com.famcura.service.assistant.AiHelpingHandParserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Strictly scoped REST controller for AI Helping Hand.
 *
 * All endpoints require JWT authentication.
 * Read-only access: family member lookup only.
 * Write actions: strictly limited to confirm/family-member, confirm/appointment,
 * and confirm/medication—never executed before explicit user confirmation.
 */
@RestController
@RequestMapping("/api/v1/assistant")
@RequiredArgsConstructor
public class AiAssistantController {

    private final AiHelpingHandParserService parserService;
    private final AiAssistantActionService actionService;

    @GetMapping("/members")
    public ResponseEntity<ApiResponse<List<MemberOption>>> listMembers(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        List<MemberOption> members = actionService.listAuthorizedMembers(currentUser.getId());
        return ResponseEntity.ok(ApiResponse.ok("Authorized family members loaded", members));
    }

    @PostMapping("/parse")
    public ResponseEntity<ApiResponse<ParseResponse>> parse(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody ParseRequest request
    ) {
        ParseResponse response = parserService.parse(currentUser.getId(), request);
        return ResponseEntity.ok(ApiResponse.ok("Instruction analyzed", response));
    }

    @PostMapping("/confirm/family-member")
    public ResponseEntity<ApiResponse<ExecuteActionResponse>> confirmFamilyMember(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody ConfirmFamilyRequest request
    ) {
        ExecuteActionResponse response = actionService.executeCreateFamilyMember(currentUser.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(response.message(), response));
    }

    @PostMapping("/confirm/appointment")
    public ResponseEntity<ApiResponse<ExecuteActionResponse>> confirmAppointment(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody ConfirmAppointmentRequest request
    ) {
        ExecuteActionResponse response = actionService.executeCreateAppointment(currentUser.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(response.message(), response));
    }

    @PostMapping("/confirm/medication")
    public ResponseEntity<ApiResponse<ExecuteActionResponse>> confirmMedication(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody ConfirmMedicationRequest request
    ) {
        ExecuteActionResponse response = actionService.executeCreateMedication(currentUser.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(response.message(), response));
    }
}
