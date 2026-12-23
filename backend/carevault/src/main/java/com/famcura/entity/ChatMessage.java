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
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * A single message inside a private family {@link ChatGroup}.
 */
@Entity
@Table(
        name = "chat_messages",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_chat_msg_client_id", columnNames = {"group_id", "client_message_id"})
        },
        indexes = {
                @Index(name = "idx_chat_messages_group_id", columnList = "group_id, id"),
                @Index(name = "idx_chat_messages_sender", columnList = "sender_user_id")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessage extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false)
    private ChatGroup group;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_user_id", nullable = false)
    private User sender;

    @Column(name = "client_message_id", length = 80)
    private String clientMessageId;

    @Enumerated(EnumType.STRING)
    @Column(name = "message_type", nullable = false, length = 20)
    @Builder.Default
    private ChatMessageType messageType = ChatMessageType.TEXT;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reply_to_message_id")
    private ChatMessage replyToMessage;

    @Column(name = "forwarded_from_message_id")
    private Long forwardedFromMessageId;

    @Column(name = "shared_resource_type", length = 40)
    private String sharedResourceType;

    @Column(name = "shared_resource_id")
    private Long sharedResourceId;

    @Column(name = "shared_member_name", length = 120)
    private String sharedMemberName;

    @Column(name = "shared_payload_json", columnDefinition = "TEXT")
    private String sharedPayloadJson;

    @Column(name = "edited", nullable = false)
    @Builder.Default
    private boolean edited = false;

    @Column(name = "edited_at")
    private Instant editedAt;

    @Column(name = "deleted", nullable = false)
    @Builder.Default
    private boolean deleted = false;

    @Column(name = "deleted_at")
    private Instant deletedAt;
}
