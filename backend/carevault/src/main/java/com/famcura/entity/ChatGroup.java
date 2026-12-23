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

/**
 * Private family group chat workspace.
 * Every family has its own isolated group; access is restricted strictly
 * to active {@link ChatParticipant} records.
 */
@Entity
@Table(
        name = "chat_groups",
        indexes = {
                @Index(name = "idx_chat_groups_owner", columnList = "owner_user_id"),
                @Index(name = "idx_chat_groups_invite_code", columnList = "invite_code", unique = true)
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatGroup extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_user_id", nullable = false)
    private User owner;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "group_image_url", columnDefinition = "MEDIUMTEXT")
    private String groupImageUrl;

    @Column(name = "invite_code", nullable = false, unique = true, length = 32)
    private String inviteCode;

    @Column(name = "active", nullable = false)
    @Builder.Default
    private boolean active = true;
}
