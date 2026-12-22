package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.medication.ReminderDtos.PushSubscriptionRequest;
import com.famcura.dto.medication.ReminderDtos.PushSubscriptionStatusResponse;
import com.famcura.dto.medication.ReminderDtos.ReminderPreferenceDto;
import com.famcura.dto.medication.ReminderDtos.ReminderResponse;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.medication.MedicationReminderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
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

import java.util.List;
import java.util.Map;

/**
 * REST endpoints for persistent medication reminders, notification preferences,
 * and Web Push device subscriptions.
 */
@RestController
@RequestMapping("/api/v1/medication-reminders")
@RequiredArgsConstructor
public class MedicationReminderController {

    private final MedicationReminderService reminderService;

    @GetMapping("/active")
    public ResponseEntity<ApiResponse<List<ReminderResponse>>> active(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Active due reminders retrieved",
                reminderService.getActiveDueReminders(currentUser.getId())
        ));
    }

    @GetMapping("/upcoming")
    public ResponseEntity<ApiResponse<List<ReminderResponse>>> upcoming(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Upcoming reminders retrieved",
                reminderService.getUpcomingReminders(currentUser.getId())
        ));
    }

    @PatchMapping("/{id}/toggle")
    public ResponseEntity<ApiResponse<ReminderResponse>> toggle(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @RequestParam("enabled") boolean enabled
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                enabled ? "Reminder enabled" : "Reminder disabled",
                reminderService.toggleReminder(currentUser.getId(), id, enabled)
        ));
    }

    @PatchMapping("/medications/{medicationId}/toggle")
    public ResponseEntity<ApiResponse<Map<String, Object>>> toggleMedicationReminders(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long medicationId,
            @RequestParam("enabled") boolean enabled
    ) {
        boolean result = reminderService.toggleMedicationReminders(currentUser.getId(), medicationId, enabled);
        return ResponseEntity.ok(ApiResponse.ok(
                result ? "Medication reminders enabled" : "Medication reminders disabled",
                Map.of("medicationId", medicationId, "enabled", result)
        ));
    }

    @PatchMapping("/schedules/{scheduleId}/toggle")
    public ResponseEntity<ApiResponse<Map<String, Object>>> toggleScheduleSlot(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long scheduleId,
            @RequestParam("enabled") boolean enabled
    ) {
        boolean result = reminderService.toggleScheduleSlot(currentUser.getId(), scheduleId, enabled);
        return ResponseEntity.ok(ApiResponse.ok(
                result ? "Schedule time reminder enabled" : "Schedule time reminder disabled",
                Map.of("scheduleId", scheduleId, "enabled", result)
        ));
    }

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<List<ReminderResponse>>> history(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Reminder history retrieved",
                reminderService.getReminderHistory(currentUser.getId())
        ));
    }

    @PostMapping("/{id}/shown")
    public ResponseEntity<ApiResponse<ReminderResponse>> markShown(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @RequestParam(value = "inApp", defaultValue = "true") boolean inApp,
            @RequestParam(value = "browser", defaultValue = "false") boolean browser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Reminder delivery recorded",
                reminderService.markShown(currentUser.getId(), id, inApp, browser)
        ));
    }

    @PostMapping("/{id}/dismiss")
    public ResponseEntity<ApiResponse<ReminderResponse>> dismiss(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Reminder dismissed",
                reminderService.dismissReminder(currentUser.getId(), id)
        ));
    }

    @GetMapping("/preferences")
    public ResponseEntity<ApiResponse<ReminderPreferenceDto>> getPreferences(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Reminder preferences retrieved",
                reminderService.getPreferences(currentUser.getId())
        ));
    }

    @PutMapping("/preferences")
    public ResponseEntity<ApiResponse<ReminderPreferenceDto>> updatePreferences(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody ReminderPreferenceDto request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Reminder preferences saved",
                reminderService.updatePreferences(currentUser.getId(), request)
        ));
    }

    @GetMapping("/push-subscriptions")
    public ResponseEntity<ApiResponse<List<PushSubscriptionStatusResponse>>> listPushSubscriptions(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Push subscriptions retrieved",
                reminderService.listPushSubscriptions(currentUser.getId())
        ));
    }

    @PostMapping("/push-subscriptions")
    public ResponseEntity<ApiResponse<PushSubscriptionStatusResponse>> registerPushSubscription(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody PushSubscriptionRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(
                "Push subscription registered",
                reminderService.registerPushSubscription(currentUser.getId(), request)
        ));
    }

    @DeleteMapping("/push-subscriptions/{id}")
    public ResponseEntity<ApiResponse<Void>> deletePushSubscription(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        reminderService.deletePushSubscription(currentUser.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Push subscription removed", null));
    }

    @PostMapping("/push-subscriptions/test")
    public ResponseEntity<ApiResponse<Map<String, Object>>> testPush(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        boolean sent = reminderService.sendTestPush(currentUser.getId());
        String msg = sent
                ? "Test Web Push notification sent to your active device(s)"
                : "Web Push is not configured on this server or no active device subscription exists";
        return ResponseEntity.ok(ApiResponse.ok(msg, Map.of("sent", sent)));
    }
}
