package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Shareable, revocable read-only Emergency Health Card linked to one
 * {@link FamilyMember}. Private documents and account credentials are NEVER
 * exposed via the public QR token.
 */
@Entity
@Table(
        name = "emergency_cards",
        indexes = {
                @Index(name = "idx_emerg_card_member", columnList = "family_member_id", unique = true),
                @Index(name = "idx_emerg_card_token", columnList = "share_token", unique = true),
                @Index(name = "idx_emerg_card_user", columnList = "user_id")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmergencyCard extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "family_member_id", nullable = false, unique = true)
    private FamilyMember familyMember;

    /** Opaque URL-safe random token embedded in the QR code. */
    @Column(name = "share_token", nullable = false, unique = true, length = 64)
    private String shareToken;

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;

    // Granular consent toggles for what appears on the public QR scan view
    @Column(name = "include_allergies_notes", nullable = false)
    @Builder.Default
    private boolean includeAllergiesNotes = true;

    @Column(name = "include_medications", nullable = false)
    @Builder.Default
    private boolean includeMedications = true;

    @Column(name = "include_vitals", nullable = false)
    @Builder.Default
    private boolean includeVitals = true;

    @Column(name = "include_doctor_contact", nullable = false)
    @Builder.Default
    private boolean includeDoctorContact = true;

    // Optional dedicated emergency contact
    @Column(name = "emergency_contact_name", length = 120)
    private String emergencyContactName;

    @Column(name = "emergency_contact_relation", length = 60)
    private String emergencyContactRelation;

    @Column(name = "emergency_contact_phone", length = 40)
    private String emergencyContactPhone;

    @Column(name = "access_count", nullable = false)
    @Builder.Default
    private long accessCount = 0;

    @Column(name = "last_accessed_at")
    private Instant lastAccessedAt;

    @Column(name = "regenerated_at")
    private Instant regeneratedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;
}
