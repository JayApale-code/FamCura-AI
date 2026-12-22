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

import java.time.Instant;

/**
 * Persists a validated, source-traceable contextual health summary.
 * Historical summaries are NEVER silently overwritten so users can always see
 * when new records have arrived since the last summary generation.
 */
@Entity
@Table(
        name = "health_summaries",
        indexes = {
                @Index(name = "idx_health_sum_user_created", columnList = "user_id, created_at"),
                @Index(name = "idx_health_sum_user_scope", columnList = "user_id, family_member_scope, created_at")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthSummary extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_member_id")
    private FamilyMember familyMember;

    /** "ALL", "SELF", or numeric familyMemberId string. */
    @Column(name = "family_member_scope", nullable = false, length = 32)
    @Builder.Default
    private String familyMemberScope = "ALL";

    @Column(name = "patient_label", nullable = false, length = 160)
    private String patientLabel;

    @Enumerated(EnumType.STRING)
    @Column(name = "summary_type", nullable = false, length = 30)
    private SummaryType summaryType;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "executive_summary", columnDefinition = "MEDIUMTEXT")
    private String executiveSummary;

    @Column(name = "payload_json", nullable = false, columnDefinition = "MEDIUMTEXT")
    private String payloadJson;

    @Column(name = "generation_mode", nullable = false, length = 32)
    private String generationMode; // GEMINI_ENHANCED or EVIDENCE_SYNTHESIS

    @Column(name = "model_used", length = 80)
    private String modelUsed;

    @Column(name = "document_count", nullable = false)
    private int documentCount;

    @Column(name = "medication_count", nullable = false)
    private int medicationCount;

    @Column(name = "dose_outcome_count", nullable = false)
    private int doseOutcomeCount;

    @Column(name = "included_doc_ids_json", columnDefinition = "TEXT")
    private String includedDocIdsJson;

    @Column(name = "included_med_ids_json", columnDefinition = "TEXT")
    private String includedMedIdsJson;

    @Column(name = "source_watermark_utc", nullable = false)
    private Instant sourceWatermarkUtc;

    @Column(name = "validation_passed", nullable = false)
    @Builder.Default
    private boolean validationPassed = true;

    @Column(name = "validation_notes_json", columnDefinition = "TEXT")
    private String validationNotesJson;
}
