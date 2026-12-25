package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Holds a validated registration request until the user proves ownership
 * of their email address via a 6-digit OTP.
 *
 * Passwords are already BCrypt-hashed before persisting here—never plaintext.
 * No active {@link User} row is created until OTP verification succeeds.
 */
@Entity
@Table(
        name = "pending_registrations",
        indexes = {
                @Index(name = "idx_pending_reg_email", columnList = "email", unique = true),
                @Index(name = "idx_pending_reg_expires_at", columnList = "expires_at")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PendingRegistration extends BaseEntity {

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(name = "email", nullable = false, unique = true, length = 180)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "phone_number", length = 30)
    private String phoneNumber;

    @Column(name = "terms_accepted_at", nullable = false)
    private Instant termsAcceptedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
}
