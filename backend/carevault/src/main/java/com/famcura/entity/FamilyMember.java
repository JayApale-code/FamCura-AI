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

import java.time.LocalDate;

/**
 * Represents a family member health profile managed under one {@link User} account.
 *
 * Deletion strategy (future-proofing Phases 4–8):
 * Uses soft deletion ({@code active = false}) instead of hard SQL DELETE with cascade.
 * This ensures removing a family profile never accidentally wipes out historical
 * medical documents, prescriptions, metrics, medications, or appointments.
 */
@Entity
@Table(
        name = "family_members",
        indexes = {
                @Index(name = "idx_family_members_user_active", columnList = "user_id, active"),
                @Index(name = "idx_family_members_user_primary", columnList = "user_id, is_primary")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FamilyMember extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(name = "relationship", nullable = false, length = 20)
    private Relationship relationship;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(name = "gender", length = 25)
    private Gender gender;

    @Enumerated(EnumType.STRING)
    @Column(name = "blood_group", length = 20)
    @Builder.Default
    private BloodGroup bloodGroup = BloodGroup.UNKNOWN;

    @Column(name = "phone_number", length = 30)
    private String phoneNumber;

    @Column(name = "email", length = 180)
    private String email;

    @Column(name = "profile_image_url", columnDefinition = "MEDIUMTEXT")
    private String profileImageUrl;

    @Column(name = "notes", length = 1000)
    private String notes;

    @Column(name = "is_primary", nullable = false)
    @Builder.Default
    private boolean primaryMember = false;

    @Column(name = "active", nullable = false)
    @Builder.Default
    private boolean active = true;
}
