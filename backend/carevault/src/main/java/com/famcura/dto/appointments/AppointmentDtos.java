package com.famcura.dto.appointments;

import com.famcura.entity.AppointmentStatus;
import com.famcura.entity.AppointmentType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public final class AppointmentDtos {
    private AppointmentDtos() {}

    public record AppointmentRequest(
            Long familyMemberId,
            @NotBlank(message = "Appointment title is required")
            @Size(max = 180)
            String title,
            @NotNull(message = "Appointment type is required")
            AppointmentType appointmentType,
            @Size(max = 150) String doctorName,
            @Size(max = 120) String specialty,
            @Size(max = 180) String facilityName,
            @Size(max = 300) String locationAddress,
            @Size(max = 40) String contactPhone,
            @Size(max = 180) String contactEmail,
            @NotNull(message = "Appointment date is required")
            LocalDate appointmentDate,
            @NotNull(message = "Appointment time is required")
            LocalTime appointmentTime,
            @Size(max = 64) String timezone,
            @Min(5) @Max(480) Integer durationMinutes,
            @Size(max = 500) String reason,
            @Size(max = 1000) String preparationNotes,
            @Size(max = 1500) String questionsToAsk,
            Long linkedDocumentId,
            Long linkedSummaryId,
            Boolean reminderEnabled,
            List<Integer> reminderMinutesList
    ) {}

    public record CompleteAppointmentRequest(
            @Size(max = 2000) String visitSummary,
            @Size(max = 2000) String doctorObservations,
            @Size(max = 1000) String testsRecommended,
            @Size(max = 1500) String followUpInstructions,
            LocalDate followUpDate,
            Long linkedDocumentId
    ) {}

    public record RescheduleRequest(
            @NotNull LocalDate appointmentDate,
            @NotNull LocalTime appointmentTime,
            @Size(max = 64) String timezone,
            @Size(max = 500) String reason
    ) {}

    public record AppointmentResponse(
            Long id,
            Long familyMemberId,
            String patientName,
            String title,
            AppointmentType appointmentType,
            String appointmentTypeLabel,
            AppointmentStatus status,
            String statusLabel,
            String doctorName,
            String specialty,
            String facilityName,
            String locationAddress,
            String contactPhone,
            String contactEmail,
            LocalDate appointmentDate,
            LocalTime appointmentTime,
            Instant scheduledAtUtc,
            String timezone,
            int durationMinutes,
            String reason,
            String preparationNotes,
            String questionsToAsk,
            String visitSummary,
            String doctorObservations,
            String testsRecommended,
            String followUpInstructions,
            LocalDate followUpDate,
            String notesSource,
            Long linkedDocumentId,
            String linkedDocumentTitle,
            Long linkedSummaryId,
            String linkedSummaryTitle,
            boolean reminderEnabled,
            int reminderMinutesBefore,
            List<AppointmentReminderDto> reminders,
            Instant createdAt
    ) {}

    public record AppointmentStatsResponse(
            long total,
            long upcoming,
            long today,
            long completed,
            long cancelled,
            long missed,
            AppointmentResponse nextAppointment,
            List<MemberApptOption> members
    ) {}

    public record MemberApptOption(
            String scope,
            String label,
            String relationship,
            long upcomingCount
    ) {}

    public record AppointmentReminderDto(
            Long id,
            Long appointmentId,
            String appointmentTitle,
            String patientName,
            int minutesBefore,
            Instant scheduledForUtc,
            LocalDate appointmentDate,
            LocalTime appointmentTime,
            String status,
            boolean enabled,
            boolean inAppShown,
            boolean browserShown,
            boolean pushSent,
            String title,
            String message
    ) {}

    public record SavedDoctorRequest(
            @NotBlank @Size(max = 150) String doctorName,
            @Size(max = 120) String specialty,
            @Size(max = 180) String facilityName,
            @Size(max = 300) String address,
            @Size(max = 40) String phone,
            @Size(max = 180) String email,
            @Size(max = 500) String notes
    ) {}

    public record SavedDoctorResponse(
            Long id,
            String doctorName,
            String specialty,
            String facilityName,
            String address,
            String phone,
            String email,
            String notes
    ) {}

    public record PrepareAppointmentResponse(
            AppointmentResponse appointment,
            String patientProfileSummary,
            List<String> allergyNotes,
            List<String> activeMedications,
            List<String> recentDocuments,
            List<String> latestMetrics,
            List<String> previousAppointmentNotes,
            List<String> suggestedQuestions,
            String disclaimer
    ) {}
}
