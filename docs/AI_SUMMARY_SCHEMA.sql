-- ==============================================================================
-- FamCura AI — Contextual AI Summary History Schema (Additive Only)
-- ==============================================================================
-- Compatible with MySQL 8+ and TiDB Cloud.
-- Preserves all historical summaries and tracks freshness against source records.
-- ==============================================================================

CREATE TABLE IF NOT EXISTS health_summaries (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    user_id BIGINT NOT NULL,
    family_member_id BIGINT NULL,
    family_member_scope VARCHAR(32) NOT NULL DEFAULT 'ALL',
    patient_label VARCHAR(160) NOT NULL,
    summary_type VARCHAR(30) NOT NULL,
    title VARCHAR(200) NOT NULL,
    executive_summary MEDIUMTEXT NULL,
    payload_json MEDIUMTEXT NOT NULL,
    generation_mode VARCHAR(32) NOT NULL,
    model_used VARCHAR(80) NULL,
    document_count INT NOT NULL DEFAULT 0,
    medication_count INT NOT NULL DEFAULT 0,
    dose_outcome_count INT NOT NULL DEFAULT 0,
    included_doc_ids_json TEXT NULL,
    included_med_ids_json TEXT NULL,
    source_watermark_utc DATETIME(6) NOT NULL,
    validation_passed BIT(1) NOT NULL DEFAULT b'1',
    validation_notes_json TEXT NULL,
    PRIMARY KEY (id),
    INDEX idx_health_sum_user_created (user_id, created_at),
    INDEX idx_health_sum_user_scope (user_id, family_member_scope, created_at),
    CONSTRAINT fk_health_sum_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_health_sum_member FOREIGN KEY (family_member_id) REFERENCES family_members (id)
);
