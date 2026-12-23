-- Additive schema for FamCura AI Family Chat (Group Chat) Module
-- Safe to execute multiple times on MySQL / TiDB Cloud.
-- Existing tables and data are not modified.

CREATE TABLE IF NOT EXISTS chat_groups (
    id BIGINT NOT NULL AUTO_INCREMENT,
    owner_user_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500) NULL,
    group_image_url MEDIUMTEXT NULL,
    invite_code VARCHAR(32) NOT NULL,
    active BIT(1) NOT NULL DEFAULT b'1',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chat_groups_invite_code (invite_code),
    KEY idx_chat_groups_owner (owner_user_id),
    CONSTRAINT fk_chat_groups_owner FOREIGN KEY (owner_user_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS chat_participants (
    id BIGINT NOT NULL AUTO_INCREMENT,
    group_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(20) NOT NULL DEFAULT 'MEMBER',
    muted BIT(1) NOT NULL DEFAULT b'0',
    active BIT(1) NOT NULL DEFAULT b'1',
    last_read_message_id BIGINT NULL,
    last_read_at DATETIME(6) NULL,
    removed_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chat_participant_group_user (group_id, user_id),
    KEY idx_chat_participants_user_active (user_id, active),
    KEY idx_chat_participants_group_active (group_id, active),
    CONSTRAINT fk_chat_participants_group FOREIGN KEY (group_id) REFERENCES chat_groups (id),
    CONSTRAINT fk_chat_participants_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS chat_messages (
    id BIGINT NOT NULL AUTO_INCREMENT,
    group_id BIGINT NOT NULL,
    sender_user_id BIGINT NOT NULL,
    client_message_id VARCHAR(80) NULL,
    message_type VARCHAR(20) NOT NULL DEFAULT 'TEXT',
    content TEXT NULL,
    reply_to_message_id BIGINT NULL,
    forwarded_from_message_id BIGINT NULL,
    shared_resource_type VARCHAR(40) NULL,
    shared_resource_id BIGINT NULL,
    shared_member_name VARCHAR(120) NULL,
    shared_payload_json TEXT NULL,
    edited BIT(1) NOT NULL DEFAULT b'0',
    edited_at DATETIME(6) NULL,
    deleted BIT(1) NOT NULL DEFAULT b'0',
    deleted_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chat_msg_client_id (group_id, client_message_id),
    KEY idx_chat_messages_group_id (group_id, id),
    KEY idx_chat_messages_sender (sender_user_id),
    CONSTRAINT fk_chat_messages_group FOREIGN KEY (group_id) REFERENCES chat_groups (id),
    CONSTRAINT fk_chat_messages_sender FOREIGN KEY (sender_user_id) REFERENCES users (id),
    CONSTRAINT fk_chat_messages_reply FOREIGN KEY (reply_to_message_id) REFERENCES chat_messages (id)
);

CREATE TABLE IF NOT EXISTS chat_attachments (
    id BIGINT NOT NULL AUTO_INCREMENT,
    message_id BIGINT NOT NULL,
    group_id BIGINT NOT NULL,
    uploaded_by_user_id BIGINT NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    stored_key VARCHAR(500) NOT NULL,
    content_type VARCHAR(120) NOT NULL,
    file_size_bytes BIGINT NOT NULL,
    vault_document_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_chat_attachments_message (message_id),
    KEY idx_chat_attachments_group (group_id),
    CONSTRAINT fk_chat_attachments_message FOREIGN KEY (message_id) REFERENCES chat_messages (id),
    CONSTRAINT fk_chat_attachments_group FOREIGN KEY (group_id) REFERENCES chat_groups (id),
    CONSTRAINT fk_chat_attachments_user FOREIGN KEY (uploaded_by_user_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS message_reactions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    message_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    emoji VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_msg_reaction_user_emoji (message_id, user_id, emoji),
    KEY idx_msg_reactions_message (message_id),
    CONSTRAINT fk_msg_reactions_message FOREIGN KEY (message_id) REFERENCES chat_messages (id),
    CONSTRAINT fk_msg_reactions_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE IF NOT EXISTS message_read_status (
    id BIGINT NOT NULL AUTO_INCREMENT,
    message_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    read_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_msg_read_msg_user (message_id, user_id),
    KEY idx_msg_read_message (message_id),
    CONSTRAINT fk_msg_read_message FOREIGN KEY (message_id) REFERENCES chat_messages (id),
    CONSTRAINT fk_msg_read_user FOREIGN KEY (user_id) REFERENCES users (id)
);
