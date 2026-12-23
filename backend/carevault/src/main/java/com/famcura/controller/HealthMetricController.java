package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.metrics.HealthMetricDtos.MetricDashboardResponse;
import com.famcura.dto.metrics.HealthMetricDtos.MetricReadingRequest;
import com.famcura.dto.metrics.HealthMetricDtos.MetricReadingResponse;
import com.famcura.dto.metrics.HealthMetricDtos.MetricReminderRequest;
import com.famcura.dto.metrics.HealthMetricDtos.MetricReminderResponse;
import com.famcura.dto.metrics.HealthMetricDtos.MetricTrendResponse;
import com.famcura.dto.metrics.HealthMetricDtos.PageResponse;
import com.famcura.entity.HealthMetricType;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.metrics.HealthMetricService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * REST endpoints for Personal & Family Health Metrics, trends, CSV export,
 * and measurement reminders. All endpoints require JWT authentication.
 */
@RestController
@RequestMapping("/api/v1/health-metrics")
@RequiredArgsConstructor
public class HealthMetricController {

    private final HealthMetricService metricService;

    @GetMapping("/dashboard")
    public ResponseEntity<ApiResponse<MetricDashboardResponse>> dashboard(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "familyMemberScope", defaultValue = "ALL") String scope
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Health metrics dashboard retrieved",
                metricService.getDashboard(currentUser.getId(), scope)
        ));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<MetricReadingResponse>>> list(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "familyMemberScope", defaultValue = "ALL") String scope,
            @RequestParam(value = "metricType", required = false) HealthMetricType metricType,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(value = "q", required = false) String q,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "25") int size
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Health measurements retrieved",
                metricService.list(currentUser.getId(), scope, metricType, from, to, q, page, size)
        ));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<MetricReadingResponse>> create(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody MetricReadingRequest request
    ) {
        MetricReadingResponse created = metricService.create(currentUser.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Health measurement saved", created));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<MetricReadingResponse>> update(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @Valid @RequestBody MetricReadingRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Health measurement updated",
                metricService.update(currentUser.getId(), id, request)
        ));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        metricService.delete(currentUser.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Health measurement deleted", null));
    }

    @GetMapping("/trends")
    public ResponseEntity<ApiResponse<MetricTrendResponse>> trends(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "familyMemberScope", defaultValue = "ALL") String scope,
            @RequestParam("metricType") HealthMetricType metricType,
            @RequestParam(value = "unit", required = false) String unit,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Health metric trend retrieved",
                metricService.getTrend(currentUser.getId(), scope, metricType, unit, from, to)
        ));
    }

    @GetMapping("/export/csv")
    public ResponseEntity<byte[]> exportCsv(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "familyMemberScope", defaultValue = "ALL") String scope,
            @RequestParam(value = "metricType", required = false) HealthMetricType metricType,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        String csv = metricService.exportCsv(currentUser.getId(), scope, metricType, from, to);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"famcura-health-metrics.csv\"")
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store, max-age=0")
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    // Measurement Reminders (separate from medication reminders)

    @GetMapping("/reminders")
    public ResponseEntity<ApiResponse<List<MetricReminderResponse>>> listReminders(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Measurement reminders retrieved",
                metricService.listReminders(currentUser.getId())
        ));
    }

    @PostMapping("/reminders")
    public ResponseEntity<ApiResponse<MetricReminderResponse>> createReminder(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody MetricReminderRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Measurement reminder created", metricService.createReminder(currentUser.getId(), request)));
    }

    @PatchMapping("/reminders/{id}/toggle")
    public ResponseEntity<ApiResponse<MetricReminderResponse>> toggleReminder(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @RequestParam("enabled") boolean enabled
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                enabled ? "Reminder enabled" : "Reminder disabled",
                metricService.toggleReminder(currentUser.getId(), id, enabled)
        ));
    }

    @PostMapping("/reminders/{id}/complete")
    public ResponseEntity<ApiResponse<MetricReminderResponse>> completeReminder(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Measurement reminder marked completed",
                metricService.completeReminder(currentUser.getId(), id)
        ));
    }

    @PostMapping("/reminders/{id}/snooze")
    public ResponseEntity<ApiResponse<MetricReminderResponse>> snoozeReminder(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @RequestParam(value = "minutes", defaultValue = "30") int minutes
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Measurement reminder snoozed",
                metricService.snoozeReminder(currentUser.getId(), id, minutes)
        ));
    }

    @DeleteMapping("/reminders/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteReminder(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        metricService.deleteReminder(currentUser.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Measurement reminder deleted", null));
    }
}
