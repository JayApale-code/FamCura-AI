package com.famcura.dto.medication;

import com.famcura.entity.ReminderStatus;
import com.famcura.entity.ReminderType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

public final class ReminderDtos {
    private ReminderDtos() {}

    public record ReminderResponse(
            Long id,
            Long doseId,
            Long medicationId,
            String medicationName,
            String dosage,
            Long familyMemberId,
            String patientName,
            ReminderType reminderType,
            ReminderStatus status,
            com.famcura.entity.DoseStatus doseStatus,
            Instant scheduledForUtc,
            LocalDate scheduledDate,
            LocalTime scheduledTime,
            String timezone,
            Instant snoozedUntil,
            Instant deliveredAt,
            Instant acknowledgedAt,
            boolean inAppShown,
            boolean browserShown,
            boolean pushSent,
            boolean soundEnabled,
            String title,
            String message
    ) {}

    public record ReminderActionRequest(
            @Size(max = 300)
            String skipReason,
            @Size(max = 1000)
            String notes,
            @Min(5) @Max(240)
            Integer snoozeMinutes
    ) {}

    public record ReminderPreferenceDto(
            @NotBlank @Size(max = 64)
            String timezone,
            boolean inAppEnabled,
            boolean browserEnabled,
            boolean webPushEnabled,
            boolean soundEnabled,
            @Size(max = 30)
            String soundTone,
            @Min(0) @Max(120)
            int upcomingLeadMinutes,
            @Min(5) @Max(720)
            int missedGraceMinutes,
            @Min(5) @Max(240)
            int defaultSnoozeMinutes,
            LocalTime quietHoursStart,
            LocalTime quietHoursEnd,
            boolean webPushConfigured,
            String vapidPublicKey,
            long activePushDeviceCount,
            String backgroundDeliveryNotice
    ) {}

    public record PushSubscriptionRequest(
            @NotBlank
            String endpoint,
            @NotBlank
            String p256dh,
            @NotBlank
            String auth,
            @Size(max = 255)
            String userAgent,
            @Size(max = 64)
            String timezone
    ) {}

    public record PushSubscriptionStatusResponse(
            Long id,
            boolean enabled,
            String endpointHint,
            String userAgent,
            Instant lastSuccessAt,
            int failureCount,
            Instant createdAt
    ) {}
}
