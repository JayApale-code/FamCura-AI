package com.famcura.entity;

/**
 * Security audit event types for Medical Vault operations.
 * Audit entries intentionally never store medical document contents.
 */
public enum VaultAuditAction {
    UPLOAD,
    PREVIEW,
    DOWNLOAD,
    UPDATE_METADATA,
    DELETE,
    AI_ANALYZE_REQUEST,
    AI_ANALYZE_SUCCESS,
    AI_ANALYZE_UNAVAILABLE,
    AI_ANALYZE_FAILED,
    AI_CONFIRM_VERIFIED
}
