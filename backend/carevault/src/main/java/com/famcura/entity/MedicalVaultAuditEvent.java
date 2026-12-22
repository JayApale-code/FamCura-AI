package com.famcura.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Security audit trail for Medical Vault operations.
 * Intentionally excludes document contents, diagnoses, notes, and sensitive filenames.
 */
@Entity
@Table(
        name = "medical_vault_audit_events",
        indexes = {
                @Index(name = "idx_vault_audit_user_created", columnList = "user_id, created_at"),
                @Index(name = "idx_vault_audit_doc", columnList = "document_id")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MedicalVaultAuditEvent extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "document_id")
    private Long documentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 35)
    private VaultAuditAction action;

    @Column(name = "outcome", nullable = false, length = 30)
    private String outcome;

    @Column(name = "details", length = 300)
    private String details;
}
