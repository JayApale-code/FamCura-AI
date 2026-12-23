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
 * Links an authenticated {@link User} to a {@link ChatGroup} with role and read cursor.
 */
@Entity
@Table(
        name = "chat_participants",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_chat_participant_group_user", columnNames = {"group_id", "user_id"})
        },
        indexes = {
                @Index(name = "idx_chat_participants_user_active", columnList = "user_id, active"),
                @Index(name = "idx_chat_participants_group_active", columnList = "group_id, active")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatParticipant extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false)
    private ChatGroup group;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    @Builder.Default
    private ChatRole role = ChatRole.MEMBER;

    @Column(name = "muted", nullable = false)
    @Builder.Default
    private boolean muted = false;

    @Column(name = "active", nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(name = "last_read_message_id")
    private Long lastReadMessageId;

    @Column(name = "last_read_at")
    private Instant lastReadAt;

    @Column(name = "removed_at")
    private Instant removedAt;
}
