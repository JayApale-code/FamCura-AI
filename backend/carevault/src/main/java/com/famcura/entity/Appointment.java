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
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Tracks a scheduled medical appointment, follow-up, lab test, or consultation
 * for the account holder or an active {@link FamilyMember}.
 */
@Entity
@Table(
        name = "appointments",
        indexes = {
                @Index(name = "idx_appt_user_date", columnList = "user_id, appointment_date"),
                @Index(name = "idx_appt_user_status", columnList = "user_id, status"),
                @Index(name = "idx_appt_user_member", columnList = "user_id, family_member_id, appointment_date")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Appointment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "family_member_id")
    private FamilyMember familyMember;

    @Column(name = "title", nullable = false, length = 180)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(name = "appointment_type", nullable = false, length = 24)
    @Builder.Default
    private AppointmentType appointmentType = AppointmentType.CONSULTATION;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private AppointmentStatus status = AppointmentStatus.UPCOMING;

    @Column(name = "doctor_name", length = 150)
    private String doctorName;

    @Column(name = "specialty", length = 120)
    private String specialty;

    @Column(name = "facility_name", length = 180)
    private String facilityName;

    @Column(name = "location_address", length = 300)
    private String locationAddress;

    @Column(name = "contact_phone", length = 40)
    private String contactPhone;

    @Column(name = "contact_email", length = 180)
    private String contactEmail;

    @Column(name = "appointment_date", nullable = false)
    private LocalDate appointmentDate;

    @Column(name = "appointment_time", nullable = false)
    private LocalTime appointmentTime;

    @Column(name = "scheduled_at_utc", nullable = false)
    private Instant scheduledAtUtc;

    @Column(name = "timezone", nullable = false, length = 64)
    @Builder.Default
    private String timezone = "UTC";

    @Column(name = "duration_minutes", nullable = false)
    @Builder.Default
    private int durationMinutes = 30;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "preparation_notes", length = 1000)
    private String preparationNotes;

    @Column(name = "questions_to_ask", length = 1500)
    private String questionsToAsk;

    @Column(name = "visit_summary", length = 2000)
    private String visitSummary;

    @Column(name = "doctor_observations", length = 2000)
    private String doctorObservations;

    @Column(name = "tests_recommended", length = 1000)
    private String testsRecommended;

    @Column(name = "follow_up_instructions", length = 1500)
    private String followUpInstructions;

    @Column(name = "follow_up_date")
    private LocalDate followUpDate;

    /** Clear provenance tag: always USER_ENTERED unless explicitly confirmed otherwise. */
    @Column(name = "notes_source", nullable = false, length = 30)
    @Builder.Default
    private String notesSource = "USER_ENTERED";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_document_id")
    private MedicalDocument linkedDocument;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_summary_id")
    private HealthSummary linkedSummary;

    @Column(name = "reminder_enabled", nullable = false)
    @Builder.Default
    private boolean reminderEnabled = true;

    @Column(name = "reminder_minutes_before", nullable = false)
    @Builder.Default
    private int reminderMinutesBefore = 60;
}
