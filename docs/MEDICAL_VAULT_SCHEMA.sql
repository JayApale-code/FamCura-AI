-- =============================================================================
-- FamCura AI — Phase 4 Medical Vault Schema (Additive, Non-Destructive)
-- Compatible with MySQL 8+ and TiDB Cloud Serverless.
-- Does NOT drop, alter, or touch existing users, refresh_tokens, family_members,
-- or user_settings tables.
-- Original binary documents are NEVER stored in SQL (stored via FileStorageService).
-- =============================================================================

CREATE TABLE IF NOT EXISTS medical_documents (
    id                      BIGINT NOT NULL AUTO_INCREMENT,
    created_at              DATETIME(6) NOT NULL,
    updated_at              DATETIME(6) NOT NULL,
    user_id                 BIGINT NOT NULL,
    family_member_id        BIGINT NULL,
    title                   VARCHAR(200) NOT NULL,
    original_filename       VARCHAR(255) NOT NULL,
    storage_key             VARCHAR(500) NOT NULL,
    content_type            VARCHAR(100) NOT NULL,
    file_size_bytes         BIGINT NOT NULL,
    sha256_hash             VARCHAR(64) NOT NULL,
    category                VARCHAR(40) NOT NULL,
    doctor_name             VARCHAR(150) NULL,
    facility_name           VARCHAR(180) NULL,
    document_date           DATE NULL,
    diagnosis               VARCHAR(500) NULL,
    notes                   MEDIUMTEXT NULL,
    tags                    VARCHAR(500) NULL,
    processing_status       VARCHAR(30) NOT NULL,
    ai_summary              MEDIUMTEXT NULL,
    ai_extracted_json       MEDIUMTEXT NULL,
    verified_extracted_json MEDIUMTEXT NULL,
    ai_model_used           VARCHAR(80) NULL,
    ai_analyzed_at          DATETIME(6) NULL,
    user_verified_at        DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_medical_documents_storage_key (storage_key),
    KEY idx_med_docs_user_created (user_id, created_at),
    KEY idx_med_docs_user_member (user_id, family_member_id),
    KEY idx_med_docs_user_category (user_id, category),
    KEY idx_med_docs_user_date (user_id, document_date),
    KEY idx_med_docs_user_hash (user_id, sha256_hash),
    CONSTRAINT fk_med_docs_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_med_docs_family_member FOREIGN KEY (family_member_id) REFERENCES family_members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS medical_vault_audit_events (
    id          BIGINT NOT NULL AUTO_INCREMENT,
    created_at  DATETIME(6) NOT NULL,
    updated_at  DATETIME(6) NOT NULL,
    user_id     BIGINT NOT NULL,
    document_id BIGINT NULL,
    action      VARCHAR(35) NOT NULL,
    outcome     VARCHAR(30) NOT NULL,
    details     VARCHAR(300) NULL,
    PRIMARY KEY (id),
    KEY idx_vault_audit_user_created (user_id, created_at),
    KEY idx_vault_audit_doc (document_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
