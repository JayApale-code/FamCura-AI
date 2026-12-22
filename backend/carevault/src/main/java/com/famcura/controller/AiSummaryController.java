package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.summary.AiSummaryDtos.AskRecordsRequest;
import com.famcura.dto.summary.AiSummaryDtos.AskRecordsResponse;
import com.famcura.dto.summary.AiSummaryDtos.GenerateSummaryRequest;
import com.famcura.dto.summary.AiSummaryDtos.HealthSummaryListItem;
import com.famcura.dto.summary.AiSummaryDtos.HealthSummaryResponse;
import com.famcura.dto.summary.AiSummaryDtos.SummaryContextResponse;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.summary.AiSummaryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST endpoints for the contextual, source-traceable AI Summary module.
 * All endpoints require JWT authentication and enforce strict user ownership.
 */
@RestController
@RequestMapping("/api/v1/ai-summary")
@RequiredArgsConstructor
public class AiSummaryController {

    private final AiSummaryService aiSummaryService;

    @GetMapping("/context")
    public ResponseEntity<ApiResponse<SummaryContextResponse>> context(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "familyMemberScope", defaultValue = "ALL") String familyMemberScope
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Summary context retrieved",
                aiSummaryService.getContext(currentUser.getId(), familyMemberScope)
        ));
    }

    @PostMapping("/generate")
    public ResponseEntity<ApiResponse<HealthSummaryResponse>> generate(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody GenerateSummaryRequest request
    ) {
        HealthSummaryResponse created = aiSummaryService.generateSummary(currentUser.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Contextual health summary generated", created));
    }

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<List<HealthSummaryListItem>>> history(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "familyMemberScope", defaultValue = "ALL") String familyMemberScope
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Summary history retrieved",
                aiSummaryService.listHistory(currentUser.getId(), familyMemberScope)
        ));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<HealthSummaryResponse>> getById(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Health summary retrieved",
                aiSummaryService.getById(currentUser.getId(), id)
        ));
    }

    @PostMapping("/ask")
    public ResponseEntity<ApiResponse<AskRecordsResponse>> ask(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody AskRecordsRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Answer retrieved from available records",
                aiSummaryService.askRecords(currentUser.getId(), request)
        ));
    }
}
