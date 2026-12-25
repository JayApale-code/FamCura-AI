package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * Stores a SHA-256 hash of an issued refresh token for secure rotation and revocation.
 *
 * Security design:
 * - Only the hash is saved in MySQL, so a database leak cannot be used to impersonate users.
 * - Each refresh rotates the token (old token is marked revoked and linked to its replacement).
 * - If a revoked token is presented again, all active sessions for that user are revoked.
 */
@Entity
@Table(
        name = "refresh_tokens",
        indexes = {
                @Index(name = "idx_refresh_tokens_hash", columnList = "token_hash", unique = true),
                @Index(name = "idx_refresh_tokens_user_id", columnList = "user_id")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefreshToken extends BaseEntity {

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked", nullable = false)
    @Builder.Default
    private boolean revoked = false;

    @Column(name = "replaced_by_token_hash", length = 64)
    private String replacedByTokenHash;

    @Column(name = "remember_me", nullable = false)
    @Builder.Default
    private boolean rememberMe = false;

    /** Absolute maximum expiry for this session chain (never extended on refresh). */
    @Column(name = "session_expires_at")
    private Instant sessionExpiresAt;

    /** Timestamp of last meaningful authenticated activity for inactivity timeout. */
    @Column(name = "last_activity_at")
    private Instant lastActivityAt;

    @Column(name = "user_agent", length = 255)
    private String userAgent;
}
