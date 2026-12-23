package com.famcura.dto.metrics;

import com.famcura.entity.HealthMetricType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public final class HealthMetricDtos {
    private HealthMetricDtos() {}

    public record MetricReadingRequest(
            Long familyMemberId,
            @NotNull(message = "Metric type is required")
            HealthMetricType metricType,
            @Size(max = 100)
            String customLabel,
            @NotNull(message = "Primary measurement value is required")
            BigDecimal valuePrimary,
            BigDecimal valueSecondary,
            Integer pulseBpm,
            @Size(max = 60)
            String measurementDetail,
            @NotBlank(message = "Unit is required")
            @Size(max = 24)
            String unit,
            @NotNull(message = "Measurement date is required")
            LocalDate recordedDate,
            @NotNull(message = "Measurement time is required")
            LocalTime recordedTime,
            @Size(max = 64)
            String timezone,
            @Size(max = 60)
            String contextTag,
            @Size(max = 100)
            String sourceLabel,
            Long linkedDocumentId,
            @Size(max = 1000)
            String notes
    ) {}

    public record MetricReadingResponse(
            Long id,
            Long familyMemberId,
            String familyMemberName,
            HealthMetricType metricType,
            String metricTypeLabel,
            String customLabel,
            BigDecimal valuePrimary,
            BigDecimal valueSecondary,
            Integer pulseBpm,
            String measurementDetail,
            String displayValue,
            String unit,
            String convertedHint,
            LocalDate recordedDate,
            LocalTime recordedTime,
            Instant recordedAtUtc,
            String timezone,
            String contextTag,
            String sourceLabel,
            Long linkedDocumentId,
            String linkedDocumentTitle,
            String notes,
            String flagLevel,
            Instant createdAt
    ) {}

    public record MetricLatestCard(
            HealthMetricType metricType,
            String label,
            String displayValue,
            String unit,
            String previousValue,
            LocalDate lastDate,
            String flagLevel,
            int totalReadings
    ) {}

    public record BmiSummary(
            boolean available,
            Double bmiValue,
            String weightDisplay,
            String heightDisplay,
            String categoryLabel,
            String screeningNotice
    ) {}

    public record MetricInsight(
            String severity,
            String observation,
            String supportingReadings,
            String dates,
            String explanation,
            String nextStep
    ) {}

    public record MetricDashboardResponse(
            String scope,
            String patientLabel,
            long totalReadings,
            int metricsTracked,
            LocalDate lastMeasurementDate,
            BmiSummary bmi,
            List<MetricLatestCard> latestCards,
            List<MetricInsight> insights,
            List<MetricReadingResponse> recentReadings,
            List<MemberOption> members,
            String clinicalDisclaimer
    ) {}

    public record MemberOption(
            String scope,
            String label,
            String relationship,
            long readingCount
    ) {}

    public record TrendPoint(
            Long id,
            LocalDate date,
            LocalTime time,
            double valuePrimary,
            Double valueSecondary,
            String displayValue,
            String flagLevel,
            String contextTag
    ) {}

    public record MetricTrendResponse(
            HealthMetricType metricType,
            String label,
            String unit,
            LocalDate fromDate,
            LocalDate toDate,
            int count,
            Double latestValue,
            Double previousValue,
            Double minValue,
            Double maxValue,
            Double avgValue,
            String frequencyNote,
            List<TrendPoint> points,
            String limitationNote
    ) {}

    public record MetricReminderRequest(
            Long familyMemberId,
            @NotNull HealthMetricType metricType,
            @NotBlank @Size(max = 140) String title,
            @NotBlank String recurrence,
            @Size(max = 32) String daysOfWeek,
            LocalDate reminderDate,
            @NotNull LocalTime reminderTime,
            @Size(max = 64) String timezone,
            Boolean enabled,
            @Size(max = 400) String notes
    ) {}

    public record MetricReminderResponse(
            Long id,
            Long familyMemberId,
            String familyMemberName,
            HealthMetricType metricType,
            String metricTypeLabel,
            String title,
            String recurrence,
            String daysOfWeek,
            LocalDate reminderDate,
            LocalTime reminderTime,
            String timezone,
            boolean enabled,
            Instant nextDueAtUtc,
            Instant snoozedUntil,
            Instant lastCompletedAt,
            String notes
    ) {}

    public record PageResponse<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {}
}
