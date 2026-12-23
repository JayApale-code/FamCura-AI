package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.dto.chat.ChatDtos.*;
import com.famcura.security.CustomUserDetails;
import com.famcura.service.chat.ChatEventBroker;
import com.famcura.service.chat.ChatService;
import com.famcura.service.chat.ChatService.DownloadableAttachment;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * REST + real-time SSE controller for the FamCura AI Family Chat (Group Chat) module.
 * All endpoints strictly require JWT authentication and active group participation.
 */
@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final ChatEventBroker eventBroker;

    @GetMapping("/groups")
    public ResponseEntity<ApiResponse<List<ChatGroupSummaryDto>>> listGroups(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Family chat groups retrieved",
                chatService.listGroupsForUser(currentUser.getId())
        ));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<ApiResponse<UnreadCountDto>> getUnreadCount(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Unread count retrieved",
                chatService.getTotalUnread(currentUser.getId())
        ));
    }

    @GetMapping("/groups/{groupId}")
    public ResponseEntity<ApiResponse<ChatGroupDetailDto>> getGroupDetail(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Group details retrieved",
                chatService.getGroupDetail(currentUser.getId(), groupId)
        ));
    }

    @PutMapping("/groups/{groupId}")
    public ResponseEntity<ApiResponse<ChatGroupDetailDto>> updateGroup(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @Valid @RequestBody UpdateGroupRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Group details updated",
                chatService.updateGroup(currentUser.getId(), groupId, request)
        ));
    }

    @PostMapping("/groups/{groupId}/invite-code/regenerate")
    public ResponseEntity<ApiResponse<ChatGroupDetailDto>> regenerateInviteCode(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Invite code regenerated",
                chatService.regenerateInviteCode(currentUser.getId(), groupId)
        ));
    }

    @PostMapping("/groups/join")
    public ResponseEntity<ApiResponse<ChatGroupSummaryDto>> joinGroup(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @Valid @RequestBody JoinGroupRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Joined family chat group",
                chatService.joinByInviteCode(currentUser.getId(), request)
        ));
    }

    @PostMapping("/groups/{groupId}/participants")
    public ResponseEntity<ApiResponse<ChatGroupDetailDto>> addParticipant(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @Valid @RequestBody AddParticipantRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Family member added to chat",
                chatService.addParticipantByEmail(currentUser.getId(), groupId, request)
        ));
    }

    @PatchMapping("/groups/{groupId}/participants/{participantId}/role")
    public ResponseEntity<ApiResponse<ChatGroupDetailDto>> updateParticipantRole(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @PathVariable Long participantId,
            @Valid @RequestBody UpdateParticipantRoleRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Participant role updated",
                chatService.updateParticipantRole(currentUser.getId(), groupId, participantId, request.role())
        ));
    }

    @DeleteMapping("/groups/{groupId}/participants/{participantId}")
    public ResponseEntity<ApiResponse<Void>> removeParticipant(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @PathVariable Long participantId
    ) {
        chatService.removeParticipant(currentUser.getId(), groupId, participantId);
        return ResponseEntity.ok(ApiResponse.ok("Participant removed from chat", null));
    }

    @PatchMapping("/groups/{groupId}/mute")
    public ResponseEntity<ApiResponse<Void>> toggleMute(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @RequestParam("muted") boolean muted
    ) {
        chatService.toggleMute(currentUser.getId(), groupId, muted);
        return ResponseEntity.ok(ApiResponse.ok(
                muted ? "Notifications muted" : "Notifications unmuted", null
        ));
    }

    @GetMapping("/groups/{groupId}/messages")
    public ResponseEntity<ApiResponse<MessagePageDto>> listMessages(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "40") int limit,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Messages retrieved",
                chatService.listMessages(currentUser.getId(), groupId, beforeId, limit, search)
        ));
    }

    @PostMapping("/groups/{groupId}/messages")
    public ResponseEntity<ApiResponse<ChatMessageDto>> sendMessage(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @Valid @RequestBody SendMessageRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Message sent",
                chatService.sendMessage(currentUser.getId(), groupId, request)
        ));
    }

    @PostMapping(value = "/groups/{groupId}/messages/attachment", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ChatMessageDto>> sendAttachment(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String caption,
            @RequestParam(required = false) String clientMessageId,
            @RequestParam(required = false) Long replyToMessageId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Attachment sent",
                chatService.sendAttachment(currentUser.getId(), groupId, file, caption, clientMessageId, replyToMessageId)
        ));
    }

    @GetMapping("/groups/{groupId}/attachments/{attachmentId}/download")
    public ResponseEntity<Resource> downloadAttachment(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @PathVariable Long attachmentId,
            @RequestParam(defaultValue = "false") boolean inline
    ) {
        DownloadableAttachment da = chatService.loadAttachment(currentUser.getId(), groupId, attachmentId);
        MediaType mt = MediaType.APPLICATION_OCTET_STREAM;
        try {
            mt = MediaType.parseMediaType(da.attachment().getContentType());
        } catch (Exception ignored) {
            // fallback octet-stream
        }
        ContentDisposition disp = (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(da.attachment().getOriginalFilename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(mt)
                .header(HttpHeaders.CONTENT_DISPOSITION, disp.toString())
                .body(da.resource());
    }

    @GetMapping("/groups/{groupId}/media")
    public ResponseEntity<ApiResponse<List<AttachmentDto>>> listMedia(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Shared media retrieved",
                chatService.listGroupMedia(currentUser.getId(), groupId)
        ));
    }

    @PutMapping("/groups/{groupId}/messages/{messageId}")
    public ResponseEntity<ApiResponse<ChatMessageDto>> editMessage(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @PathVariable Long messageId,
            @Valid @RequestBody EditMessageRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Message updated",
                chatService.editMessage(currentUser.getId(), groupId, messageId, request)
        ));
    }

    @DeleteMapping("/groups/{groupId}/messages/{messageId}")
    public ResponseEntity<ApiResponse<ChatMessageDto>> deleteMessage(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @PathVariable Long messageId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Message deleted",
                chatService.deleteMessage(currentUser.getId(), groupId, messageId)
        ));
    }

    @PostMapping("/groups/{groupId}/messages/{messageId}/reactions")
    public ResponseEntity<ApiResponse<ChatMessageDto>> toggleReaction(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @PathVariable Long messageId,
            @Valid @RequestBody ReactionRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Reaction updated",
                chatService.toggleReaction(currentUser.getId(), groupId, messageId, request)
        ));
    }

    @PostMapping("/groups/{groupId}/read")
    public ResponseEntity<ApiResponse<Void>> markRead(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId,
            @Valid @RequestBody MarkReadRequest request
    ) {
        chatService.markRead(currentUser.getId(), groupId, request.lastMessageId());
        return ResponseEntity.ok(ApiResponse.ok("Messages marked as read", null));
    }

    @GetMapping(value = "/groups/{groupId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(
            @AuthenticationPrincipal CustomUserDetails currentUser,
            @PathVariable Long groupId
    ) {
        chatService.requireActiveParticipant(groupId, currentUser.getId());
        return eventBroker.subscribe(groupId, currentUser.getId());
    }

    @GetMapping("/share-options")
    public ResponseEntity<ApiResponse<ShareOptionsResponse>> shareOptions(
            @AuthenticationPrincipal CustomUserDetails currentUser
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Shareable health items retrieved",
                chatService.getShareOptions(currentUser.getId())
        ));
    }
}
