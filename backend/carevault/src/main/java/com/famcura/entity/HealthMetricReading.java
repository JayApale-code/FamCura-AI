package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Tracks a single dated vital sign or health measurement for the account holder
 * or an active {@link FamilyMember}. Unit is stored explicitly so incompatible
 * units are never compared or plotted together.
 */
@Entity
@Table(
        name = "health_metric_readings",
        indexes = {
                @Index(name = "idx_metric_user_type_date", columnList = "user_id, metric_type, recorded_date"),
                @Index(name = "idx_metric_user_member", columnList = "user_id, family_member_id, recorded_date")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthMetricReading extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_member_id")
    private FamilyMember familyMember;

    @Enumerated(EnumType.STRING)
    @Column(name = "metric_type", nullable = false, length = 32)
    private HealthMetricType metricType;

    @Column(name = "custom_label", length = 100)
    private String customLabel;

    @Column(name = "value_primary", nullable = false, precision = 10, scale = 2)
    private BigDecimal valuePrimary;

    /** Used for diastolic blood pressure (nullable for single-value metrics). */
    @Column(name = "value_secondary", precision = 10, scale = 2)
    private BigDecimal valueSecondary;

    /** Optional pulse measured alongside blood pressure (BPM). */
    @Column(name = "pulse_bpm")
    private Integer pulseBpm;

    /** Optional measurement position (e.g., Sitting, Standing, Lying) or temp method (Oral, Ear, Forehead). */
    @Column(name = "measurement_detail", length = 60)
    private String measurementDetail;

    @Column(name = "unit", nullable = false, length = 24)
    private String unit;

    @Column(name = "recorded_date", nullable = false)
    private LocalDate recordedDate;

    @Column(name = "recorded_time", nullable = false)
    private LocalTime recordedTime;

    @Column(name = "recorded_at_utc", nullable = false)
    private Instant recordedAtUtc;

    @Column(name = "timezone", nullable = false, length = 64)
    @Builder.Default
    private String timezone = "UTC";

    @Column(name = "context_tag", length = 60)
    private String contextTag;

    @Column(name = "source_label", length = 100)
    @Builder.Default
    private String sourceLabel = "Manually entered";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_document_id")
    private MedicalDocument linkedDocument;

    @Column(name = "notes", length = 1000)
    private String notes;

    /** General non-diagnostic informational range tag: NORMAL, LOW, HIGH, CRITICAL, UNCLASSIFIED. */
    @Column(name = "flag_level", nullable = false, length = 20)
    @Builder.Default
    private String flagLevel = "UNCLASSIFIED";
}
