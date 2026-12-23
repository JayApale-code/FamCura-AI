-- ==============================================================================
-- FamCura AI — Emergency Health Card (QR Code) Schema (Additive Only)
-- ==============================================================================
-- Compatible with MySQL 8+ and TiDB Cloud.
-- Hibernate ddl-auto=update creates this automatically when enabled; run this
-- manually in TiDB Cloud SQL Editor if JPA_DDL_AUTO is set to none/validate.
-- ==============================================================================

CREATE TABLE IF NOT EXISTS emergency_cards (
    id BIGINT NOT NULL AUTO_INCREMENT,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    user_id BIGINT NOT NULL,
    family_member_id BIGINT NOT NULL,
    share_token VARCHAR(64) NOT NULL,
    enabled BIT(1) NOT NULL DEFAULT b'1',
    include_allergies_notes BIT(1) NOT NULL DEFAULT b'1',
    include_medications BIT(1) NOT NULL DEFAULT b'1',
    include_vitals BIT(1) NOT NULL DEFAULT b'1',
    include_doctor_contact BIT(1) NOT NULL DEFAULT b'1',
    emergency_contact_name VARCHAR(120) NULL,
    emergency_contact_relation VARCHAR(60) NULL,
    emergency_contact_phone VARCHAR(40) NULL,
    access_count BIGINT NOT NULL DEFAULT 0,
    last_accessed_at DATETIME(6) NULL,
    regenerated_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY idx_emerg_card_member (family_member_id),
    UNIQUE KEY idx_emerg_card_token (share_token),
    INDEX idx_emerg_card_user (user_id),
    CONSTRAINT fk_emerg_card_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_emerg_card_member FOREIGN KEY (family_member_id) REFERENCES family_members (id)
);
