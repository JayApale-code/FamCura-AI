package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentReminderDto;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentRequest;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentResponse;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentStatsResponse;
import com.famcura.dto.appointments.AppointmentDtos.CompleteAppointmentRequest;
import com.famcura.dto.appointments.AppointmentDtos.PrepareAppointmentResponse;
import com.famcura.dto.appointments.AppointmentDtos.RescheduleRequest;
import com.famcura.dto.appointments.AppointmentDtos.SavedDoctorRequest;
import com.famcura.dto.appointments.AppointmentDtos.SavedDoctorResponse;
import com.famcura.entity.AppointmentStatus;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.appointments.AppointmentService;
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
 * REST endpoints for Family Medical Appointments, visit preparation,
 * saved doctors, persistent reminders, and standard `.ics` calendar export.
 */
@RestController
@RequestMapping("/api/v1/appointments")
@RequiredArgsConstructor
public class AppointmentController {

    private final AppointmentService appointmentService;

    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<AppointmentStatsResponse>> stats(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Appointment statistics retrieved",
                appointmentService.getStats(currentUser.getId())
        ));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<AppointmentResponse>>> list(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @RequestParam(value = "familyMemberScope", defaultValue = "ALL") String scope,
            @RequestParam(value = "status", required = false) AppointmentStatus status,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(value = "q", required = false) String q
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Appointments retrieved",
                appointmentService.list(currentUser.getId(), scope, status, from, to, q)
        ));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AppointmentResponse>> create(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody AppointmentRequest request
    ) {
        AppointmentResponse created = appointmentService.create(currentUser.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Appointment scheduled", created));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<AppointmentResponse>> update(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @Valid @RequestBody AppointmentRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Appointment updated",
                appointmentService.update(currentUser.getId(), id, request)
        ));
    }

    @PostMapping("/{id}/reschedule")
    public ResponseEntity<ApiResponse<AppointmentResponse>> reschedule(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @Valid @RequestBody RescheduleRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Appointment rescheduled",
                appointmentService.reschedule(currentUser.getId(), id, request)
        ));
    }

    @PostMapping("/{id}/complete")
    public ResponseEntity<ApiResponse<AppointmentResponse>> complete(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id,
            @Valid @RequestBody CompleteAppointmentRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Appointment completed and notes saved",
                appointmentService.complete(currentUser.getId(), id, request)
        ));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ApiResponse<AppointmentResponse>> cancel(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Appointment cancelled",
                appointmentService.updateStatus(currentUser.getId(), id, AppointmentStatus.CANCELLED)
        ));
    }

    @PostMapping("/{id}/miss")
    public ResponseEntity<ApiResponse<AppointmentResponse>> miss(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Appointment marked missed",
                appointmentService.updateStatus(currentUser.getId(), id, AppointmentStatus.MISSED)
        ));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        appointmentService.delete(currentUser.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Appointment deleted", null));
    }

    @GetMapping("/{id}/prepare")
    public ResponseEntity<ApiResponse<PrepareAppointmentResponse>> prepare(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Visit preparation pack compiled",
                appointmentService.prepare(currentUser.getId(), id)
        ));
    }

    @GetMapping("/{id}/ics")
    public ResponseEntity<byte[]> exportIcs(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        String ics = appointmentService.buildIcs(currentUser.getId(), id);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"famcura-appointment-" + id + ".ics\"")
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store, max-age=0")
                .body(ics.getBytes(StandardCharsets.UTF_8));
    }

    // Reminders

    @GetMapping("/reminders/active")
    public ResponseEntity<ApiResponse<List<AppointmentReminderDto>>> activeReminders(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Active appointment reminders retrieved",
                appointmentService.getActiveReminders(currentUser.getId())
        ));
    }

    @GetMapping("/reminders/history")
    public ResponseEntity<ApiResponse<List<AppointmentReminderDto>>> reminderHistory(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Appointment reminder history retrieved",
                appointmentService.getReminderHistory(currentUser.getId())
        ));
    }

    @PatchMapping("/reminders/{reminderId}/toggle")
    public ResponseEntity<ApiResponse<AppointmentReminderDto>> toggleReminder(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long reminderId,
            @RequestParam("enabled") boolean enabled
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                enabled ? "Reminder enabled" : "Reminder disabled",
                appointmentService.toggleReminder(currentUser.getId(), reminderId, enabled)
        ));
    }

    @PostMapping("/reminders/{reminderId}/dismiss")
    public ResponseEntity<ApiResponse<AppointmentReminderDto>> dismissReminder(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long reminderId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Reminder dismissed",
                appointmentService.dismissReminder(currentUser.getId(), reminderId)
        ));
    }

    @PostMapping("/reminders/{reminderId}/snooze")
    public ResponseEntity<ApiResponse<AppointmentReminderDto>> snoozeReminder(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long reminderId,
            @RequestParam(value = "minutes", defaultValue = "15") int minutes
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Reminder snoozed",
                appointmentService.snoozeReminder(currentUser.getId(), reminderId, minutes)
        ));
    }

    // Saved Doctors

    @GetMapping("/doctors")
    public ResponseEntity<ApiResponse<List<SavedDoctorResponse>>> listDoctors(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Saved doctors retrieved",
                appointmentService.listDoctors(currentUser.getId())
        ));
    }

    @PostMapping("/doctors")
    public ResponseEntity<ApiResponse<SavedDoctorResponse>> saveDoctor(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody SavedDoctorRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Doctor saved", appointmentService.saveDoctor(currentUser.getId(), request)));
    }

    @DeleteMapping("/doctors/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteDoctor(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long id
    ) {
        appointmentService.deleteDoctor(currentUser.getId(), id);
        return ResponseEntity.ok(ApiResponse.ok("Doctor removed", null));
    }
}
