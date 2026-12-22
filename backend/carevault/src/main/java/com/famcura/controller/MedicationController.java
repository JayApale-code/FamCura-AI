package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.medication.InventoryDtos.RefillHistoryResponse;
import com.famcura.dto.medication.InventoryDtos.UpdateInventoryRequest;
import com.famcura.dto.medication.MedicationDoseResponse;
import com.famcura.dto.medication.MedicationDoseResponse.RecordDoseRequest;
import com.famcura.dto.medication.MedicationOverviewDtos.AdherenceReportResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.AiAssistantRequest;
import com.famcura.dto.medication.MedicationOverviewDtos.AiAssistantResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.CalendarDaySummary;
import com.famcura.dto.medication.MedicationOverviewDtos.MedicationDetailResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.MedicationPageResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.MedicationStatsResponse;
import com.famcura.dto.medication.MedicationOverviewDtos.SafetyCenterResponse;
import com.famcura.dto.medication.MedicationRequest;
import com.famcura.dto.medication.MedicationResponse;
import com.famcura.entity.DoseStatus;
import com.famcura.entity.MedicationStatus;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.medication.MedicationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * REST endpoints for the FamCura AI Medications Module.
 * All endpoints require JWT authentication; ownership is always derived
 * from {@link CustomUserDetails#getId()}.
 */
@RestController
@RequestMapping("/api/v1/medications")
@RequiredArgsConstructor
public class MedicationController {

    private final MedicationService medicationService;

    @PostMapping
    public ResponseEntity<ApiResponse<MedicationResponse>> create(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody MedicationRequest request
    ) {
        MedicationResponse created = medicationService.create(currentUser.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Medication added successfully", created));
    }

    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<MedicationStatsResponse>> stats(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medication statistics retrieved",
                medicationService.getStats(currentUser.getId())
        ));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<MedicationPageResponse<MedicationResponse>>> list(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "status", required = false) MedicationStatus status,
            @RequestParam(value = "filter", required = false) String filter,
            @RequestParam(value = "familyMemberScope", required = false) String familyMemberScope,
            @RequestParam(value = "sort", defaultValue = "name") String sort,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medications retrieved",
                medicationService.search(currentUser.getId(), q, status, filter, familyMemberScope, sort, page, size)
        ));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<MedicationDetailResponse>> getById(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medication details retrieved",
                medicationService.getDetailed(currentUser.getId(), id)
        ));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<MedicationResponse>> update(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @Valid @RequestBody MedicationRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medication updated successfully",
                medicationService.update(currentUser.getId(), id, request)
        ));
    }

    @PostMapping("/{id}/pause")
    public ResponseEntity<ApiResponse<MedicationResponse>> pause(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medication paused; historical records preserved",
                medicationService.changeStatus(currentUser.getId(), id, MedicationStatus.PAUSED)
        ));
    }

    @PostMapping("/{id}/resume")
    public ResponseEntity<ApiResponse<MedicationResponse>> resume(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medication resumed",
                medicationService.changeStatus(currentUser.getId(), id, MedicationStatus.ACTIVE)
        ));
    }

    @PostMapping("/{id}/complete")
    public ResponseEntity<ApiResponse<MedicationResponse>> complete(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medication marked as completed; historical records preserved",
                medicationService.changeStatus(currentUser.getId(), id, MedicationStatus.COMPLETED)
        ));
    }

    @PostMapping("/{id}/archive")
    public ResponseEntity<ApiResponse<MedicationResponse>> archive(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medication archived; historical records preserved",
                medicationService.changeStatus(currentUser.getId(), id, MedicationStatus.ARCHIVED)
        ));
    }

    @GetMapping("/schedule/daily")
    public ResponseEntity<ApiResponse<List<MedicationDoseResponse>>> dailySchedule(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "date", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(value = "familyMemberScope", required = false) String familyMemberScope
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Daily medication schedule retrieved",
                medicationService.getDailySchedule(currentUser.getId(), date, familyMemberScope)
        ));
    }

    @GetMapping("/schedule/calendar")
    public ResponseEntity<ApiResponse<List<CalendarDaySummary>>> calendar(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(value = "familyMemberScope", required = false) String familyMemberScope
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medication calendar retrieved",
                medicationService.getCalendarRange(currentUser.getId(), from, to, familyMemberScope)
        ));
    }

    @PostMapping("/doses/{doseId}/record")
    public ResponseEntity<ApiResponse<MedicationDoseResponse>> recordDose(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long doseId,
            @Valid @RequestBody RecordDoseRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Dose status recorded",
                medicationService.recordDose(currentUser.getId(), doseId, request)
        ));
    }

    @GetMapping("/doses/history")
    public ResponseEntity<ApiResponse<MedicationPageResponse<MedicationDoseResponse>>> doseHistory(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "medicationId", required = false) Long medicationId,
            @RequestParam(value = "familyMemberScope", required = false) String familyMemberScope,
            @RequestParam(value = "status", required = false) DoseStatus status,
            @RequestParam(value = "dateFrom", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(value = "dateTo", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Medication history retrieved",
                medicationService.getDoseHistory(currentUser.getId(), medicationId, familyMemberScope, status, dateFrom, dateTo, page, size)
        ));
    }

    @PostMapping("/{id}/inventory")
    public ResponseEntity<ApiResponse<MedicationResponse>> updateInventory(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @Valid @RequestBody UpdateInventoryRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Inventory updated",
                medicationService.updateInventory(currentUser.getId(), id, request)
        ));
    }

    @GetMapping("/inventory/history")
    public ResponseEntity<ApiResponse<List<RefillHistoryResponse>>> refillHistory(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Refill history retrieved",
                medicationService.getAllRefillHistory(currentUser.getId())
        ));
    }

    @GetMapping("/adherence")
    public ResponseEntity<ApiResponse<AdherenceReportResponse>> adherence(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Adherence report retrieved",
                medicationService.getAdherenceReport(currentUser.getId(), from, to)
        ));
    }

    @GetMapping("/safety-center")
    public ResponseEntity<ApiResponse<SafetyCenterResponse>> safetyCenter(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Safety center report retrieved",
                medicationService.getSafetyCenter(currentUser.getId())
        ));
    }

    @PostMapping("/assistant")
    public ResponseEntity<ApiResponse<AiAssistantResponse>> aiAssistant(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestBody AiAssistantRequest request
    ) {
        AiAssistantResponse response = medicationService.askAiAssistant(currentUser.getId(), request);
        return ResponseEntity.ok(ApiResponse.ok(response.status(), response));
    }
}
