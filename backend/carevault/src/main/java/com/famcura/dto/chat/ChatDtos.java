package com.famcura.dto.chat;

import com.famcura.entity.ChatMessageType;
import com.famcura.entity.ChatRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class ChatDtos {
    private ChatDtos() {}

    // -------------------------------------------------------------------------
    // Requests
    // -------------------------------------------------------------------------

    public record UpdateGroupRequest(
            @NotBlank(message = "Group name is required")
            @Size(min = 2, max = 120) String name,
            @Size(max = 500) String description,
            @Size(max = 200000) String groupImageUrl
    ) {}

    public record JoinGroupRequest(
            @NotBlank(message = "Invite code is required")
            @Size(max = 32) String inviteCode
    ) {}

    public record AddParticipantRequest(
            @NotBlank(message = "Email is required")
            @Email(message = "Enter a valid email address") String email,
            ChatRole role
    ) {}

    public record UpdateParticipantRoleRequest(
            @NotNull(message = "Role is required") ChatRole role
    ) {}

    public record SendMessageRequest(
            @Size(max = 80) String clientMessageId,
            @Size(max = 4000) String content,
            Long replyToMessageId,
            Long forwardedFromMessageId,
            String sharedResourceType,
            Long sharedResourceId,
            Boolean shareConfirmed
    ) {}

    public record EditMessageRequest(
            @NotBlank(message = "Message cannot be empty")
            @Size(max = 4000) String content
    ) {}

    public record ReactionRequest(
            @NotBlank(message = "Emoji is required")
            @Size(max = 16) String emoji
    ) {}

    public record MarkReadRequest(
            @NotNull(message = "Last read message ID is required") Long lastMessageId
    ) {}

    // -------------------------------------------------------------------------
    // Responses
    // -------------------------------------------------------------------------

    public record ChatGroupSummaryDto(
            Long id,
            String name,
            String description,
            String groupImageUrl,
            boolean isAdmin,
            boolean muted,
            long participantCount,
            long onlineCount,
            long unreadCount,
            String lastMessagePreview,
            String lastMessageSender,
            Instant lastMessageAt,
            Instant createdAt
    ) {}

    public record ChatParticipantDto(
            Long id,
            Long userId,
            String fullName,
            String email,
            String profileImageUrl,
            ChatRole role,
            boolean online,
            boolean isCurrentUser,
            Instant joinedAt
    ) {}

    public record FamilyProfileSnippet(
            Long id,
            String fullName,
            String relationship,
            String profileImageUrl
    ) {}

    public record ChatGroupDetailDto(
            Long id,
            String name,
            String description,
            String groupImageUrl,
            Long ownerUserId,
            String inviteCode,
            boolean isAdmin,
            boolean muted,
            long participantCount,
            long onlineCount,
            long unreadCount,
            Instant createdAt,
            List<ChatParticipantDto> participants,
            List<FamilyProfileSnippet> familyProfiles
    ) {}

    public record ReplyPreviewDto(
            Long id,
            String senderName,
            String contentPreview,
            boolean deleted
    ) {}

    public record AttachmentDto(
            Long id,
            String originalFilename,
            String contentType,
            long fileSizeBytes,
            Long vaultDocumentId,
            boolean isImage,
            Instant uploadedAt,
            String uploaderName
    ) {}

    public record ReactionSummaryDto(
            String emoji,
            long count,
            boolean reactedByMe,
            List<String> reactorNames
    ) {}

    public record SharedHealthCardDto(
            String resourceType,
            Long resourceId,
            String memberName,
            String title,
            String subtitle,
            String detail,
            String disclaimer
    ) {}

    public record ChatMessageDto(
            Long id,
            Long groupId,
            String clientMessageId,
            Long senderUserId,
            String senderName,
            String senderProfileImageUrl,
            boolean fromCurrentUser,
            ChatMessageType messageType,
            String content,
            ReplyPreviewDto replyTo,
            Long forwardedFromMessageId,
            List<AttachmentDto> attachments,
            SharedHealthCardDto sharedHealthCard,
            List<ReactionSummaryDto> reactions,
            int readByCount,
            boolean edited,
            Instant editedAt,
            boolean deleted,
            Instant deletedAt,
            Instant createdAt
    ) {}

    public record MessagePageDto(
            List<ChatMessageDto> messages,
            boolean hasMore,
            Long oldestMessageId
    ) {}

    public record UnreadCountDto(
            long totalUnread
    ) {}

    public record ShareOptionDto(
            String resourceType,
            Long resourceId,
            String memberName,
            String title,
            String subtitle,
            String detail
    ) {}

    public record ShareOptionsResponse(
            List<ShareOptionDto> appointments,
            List<ShareOptionDto> medications,
            List<ShareOptionDto> healthMetrics,
            List<ShareOptionDto> vaultDocuments,
            List<ShareOptionDto> aiSummaries
    ) {}
}
