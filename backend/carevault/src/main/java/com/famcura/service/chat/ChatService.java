package com.famcura.service.chat;

import com.famcura.dto.chat.ChatDtos.*;
import com.famcura.entity.*;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ConflictException;
import com.famcura.exception.ForbiddenException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.*;
import com.famcura.service.storage.FileStorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Core business logic for the FamCura AI private Family Chat (Group Chat) module.
 *
 * Security guarantees:
 * - Every read, write, upload, download, edit, delete, and stream verifies active
 *   {@link ChatParticipant} membership for the authenticated {@code userId}.
 * - Cross-family access and removed-member access are strictly rejected (403/404).
 * - Sensitive health shares require explicit user confirmation ({@code shareConfirmed=true}).
 * - Attachments live exclusively behind {@link FileStorageService} with safe server keys.
 * - Message contents are never logged.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    public static final long MAX_ATTACHMENT_BYTES = 10L * 1024L * 1024L;
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/jpeg", "image/png", "image/webp", "image/gif", "application/pdf", "text/plain"
    );
    private static final String INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String HEALTH_SHARE_DISCLAIMER =
            "Shared voluntarily from FamCura AI records. Not a confirmed medical diagnosis.";

    private final ChatGroupRepository groupRepository;
    private final ChatParticipantRepository participantRepository;
    private final ChatMessageRepository messageRepository;
    private final ChatAttachmentRepository attachmentRepository;
    private final MessageReactionRepository reactionRepository;
    private final MessageReadStatusRepository readStatusRepository;
    private final UserRepository userRepository;
    private final FamilyMemberRepository familyMemberRepository;
    private final AppointmentRepository appointmentRepository;
    private final MedicationRepository medicationRepository;
    private final HealthMetricReadingRepository metricReadingRepository;
    private final MedicalDocumentRepository documentRepository;
    private final HealthSummaryRepository summaryRepository;
    private final FileStorageService fileStorageService;
    private final ChatEventBroker eventBroker;
    private final JsonMapper jsonMapper;

    // -------------------------------------------------------------------------
    // Groups & Membership
    // -------------------------------------------------------------------------

    @Transactional
    public List<ChatGroupSummaryDto> listGroupsForUser(Long userId) {
        ensureDefaultGroupExists(userId);
        List<ChatParticipant> memberships = participantRepository.findAllByUserIdAndActiveTrueOrderByIdAsc(userId);
        List<ChatGroupSummaryDto> result = new ArrayList<>();
        for (ChatParticipant p : memberships) {
            ChatGroup g = p.getGroup();
            if (!g.isActive()) continue;
            long count = participantRepository.countByGroupIdAndActiveTrue(g.getId());
            long online = eventBroker.getOnlineUserIds(g.getId()).size();
            long unread = messageRepository.countUnreadForUser(g.getId(), userId, p.getLastReadMessageId());
            Optional<ChatMessage> lastOpt = messageRepository.findFirstByGroupIdOrderByIdDesc(g.getId());
            String preview = lastOpt.map(this::buildPreviewText).orElse("Start your family conversation");
            String lastSender = lastOpt.map(m -> m.getSender() != null ? m.getSender().getFullName() : "").orElse(null);
            Instant lastAt = lastOpt.map(ChatMessage::getCreatedAt).orElse(g.getCreatedAt());

            result.add(new ChatGroupSummaryDto(
                    g.getId(),
                    g.getName(),
                    g.getDescription(),
                    g.getGroupImageUrl(),
                    p.getRole() == ChatRole.ADMIN,
                    p.isMuted(),
                    count,
                    online,
                    unread,
                    preview,
                    lastSender,
                    lastAt,
                    g.getCreatedAt()
            ));
        }
        return result;
    }

    @Transactional
    public UnreadCountDto getTotalUnread(Long userId) {
        ensureDefaultGroupExists(userId);
        long total = 0;
        for (ChatParticipant p : participantRepository.findAllByUserIdAndActiveTrueOrderByIdAsc(userId)) {
            if (!p.getGroup().isActive() || p.isMuted()) continue;
            total += messageRepository.countUnreadForUser(p.getGroup().getId(), userId, p.getLastReadMessageId());
        }
        return new UnreadCountDto(total);
    }

    @Transactional(readOnly = true)
    public ChatGroupDetailDto getGroupDetail(Long userId, Long groupId) {
        ChatParticipant me = requireActiveParticipant(groupId, userId);
        ChatGroup group = me.getGroup();
        Set<Long> onlineIds = eventBroker.getOnlineUserIds(groupId);
        List<ChatParticipant> activeMembers =
                participantRepository.findAllByGroupIdAndActiveTrueOrderByRoleAscIdAsc(groupId);

        List<ChatParticipantDto> participantDtos = activeMembers.stream()
                .map(p -> new ChatParticipantDto(
                        p.getId(),
                        p.getUser().getId(),
                        p.getUser().getFullName(),
                        p.getUser().getEmail(),
                        p.getUser().getProfileImageUrl(),
                        p.getRole(),
                        onlineIds.contains(p.getUser().getId()),
                        p.getUser().getId().equals(userId),
                        p.getCreatedAt()
                ))
                .toList();

        List<FamilyProfileSnippet> profiles = familyMemberRepository
                .findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(group.getOwner().getId())
                .stream()
                .map(fm -> new FamilyProfileSnippet(
                        fm.getId(),
                        fm.getFullName(),
                        fm.getRelationship() != null ? fm.getRelationship().name() : "",
                        fm.getProfileImageUrl()
                ))
                .toList();

        long unread = messageRepository.countUnreadForUser(groupId, userId, me.getLastReadMessageId());
        boolean isAdmin = me.getRole() == ChatRole.ADMIN;

        return new ChatGroupDetailDto(
                group.getId(),
                group.getName(),
                group.getDescription(),
                group.getGroupImageUrl(),
                group.getOwner().getId(),
                isAdmin ? group.getInviteCode() : null,
                isAdmin,
                me.isMuted(),
                activeMembers.size(),
                onlineIds.size(),
                unread,
                group.getCreatedAt(),
                participantDtos,
                profiles
        );
    }

    @Transactional
    public ChatGroupDetailDto updateGroup(Long userId, Long groupId, UpdateGroupRequest req) {
        ChatParticipant me = requireAdmin(groupId, userId);
        ChatGroup group = me.getGroup();
        group.setName(req.name().trim());
        group.setDescription(clean(req.description()));
        if (req.groupImageUrl() != null) {
            String img = req.groupImageUrl().trim();
            if (!img.isEmpty() && !isSafeImageUrl(img)) {
                throw new BadRequestException("Group image must be a valid image URL or JPEG/PNG/WebP data URI");
            }
            group.setGroupImageUrl(img.isEmpty() ? null : img);
        }
        groupRepository.save(group);
        broadcastGroupUpdate(groupId);
        return getGroupDetail(userId, groupId);
    }

    @Transactional
    public ChatGroupDetailDto regenerateInviteCode(Long userId, Long groupId) {
        ChatParticipant me = requireAdmin(groupId, userId);
        ChatGroup group = me.getGroup();
        group.setInviteCode(generateInviteCode());
        groupRepository.save(group);
        return getGroupDetail(userId, groupId);
    }

    @Transactional
    public ChatGroupSummaryDto joinByInviteCode(Long userId, JoinGroupRequest req) {
        String code = req.inviteCode().trim().toUpperCase(Locale.ROOT);
        ChatGroup group = groupRepository.findByInviteCodeAndActiveTrue(code)
                .orElseThrow(() -> new ResourceNotFoundException("Invalid or expired family invite code"));
        User user = getUser(userId);

        Optional<ChatParticipant> existingOpt = participantRepository.findByGroupIdAndUserId(group.getId(), userId);
        if (existingOpt.isPresent()) {
            ChatParticipant existing = existingOpt.get();
            if (existing.isActive()) {
                throw new ConflictException("You are already a member of this family chat");
            }
            existing.setActive(true);
            existing.setRemovedAt(null);
            existing.setRole(ChatRole.MEMBER);
            participantRepository.save(existing);
        } else {
            participantRepository.save(ChatParticipant.builder()
                    .group(group)
                    .user(user)
                    .role(ChatRole.MEMBER)
                    .active(true)
                    .build());
        }

        postSystemMessage(group, user, user.getFullName() + " joined the family chat.");
        broadcastGroupUpdate(group.getId());
        return listGroupsForUser(userId).stream()
                .filter(g -> g.id().equals(group.getId()))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public ChatGroupDetailDto addParticipantByEmail(Long userId, Long groupId, AddParticipantRequest req) {
        ChatParticipant admin = requireAdmin(groupId, userId);
        ChatGroup group = admin.getGroup();
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        User target = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("No FamCura account found for " + email));

        Optional<ChatParticipant> existingOpt = participantRepository.findByGroupIdAndUserId(groupId, target.getId());
        if (existingOpt.isPresent()) {
            ChatParticipant existing = existingOpt.get();
            if (existing.isActive()) {
                throw new ConflictException(target.getFullName() + " is already in this group");
            }
            existing.setActive(true);
            existing.setRemovedAt(null);
            existing.setRole(req.role() != null ? req.role() : ChatRole.MEMBER);
            participantRepository.save(existing);
        } else {
            participantRepository.save(ChatParticipant.builder()
                    .group(group)
                    .user(target)
                    .role(req.role() != null ? req.role() : ChatRole.MEMBER)
                    .active(true)
                    .build());
        }

        postSystemMessage(group, admin.getUser(), admin.getUser().getFullName() + " added " + target.getFullName() + ".");
        broadcastGroupUpdate(groupId);
        return getGroupDetail(userId, groupId);
    }

    @Transactional
    public ChatGroupDetailDto updateParticipantRole(Long userId, Long groupId, Long participantId, ChatRole newRole) {
        requireAdmin(groupId, userId);
        ChatParticipant target = participantRepository.findByIdAndGroupIdAndActiveTrue(participantId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Participant not found"));
        if (target.getUser().getId().equals(target.getGroup().getOwner().getId()) && newRole != ChatRole.ADMIN) {
            throw new BadRequestException("The family group owner must remain an Admin");
        }
        target.setRole(newRole);
        participantRepository.save(target);
        broadcastGroupUpdate(groupId);
        return getGroupDetail(userId, groupId);
    }

    @Transactional
    public void removeParticipant(Long userId, Long groupId, Long participantId) {
        ChatParticipant actor = requireActiveParticipant(groupId, userId);
        ChatParticipant target = participantRepository.findByIdAndGroupIdAndActiveTrue(participantId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Participant not found"));

        boolean isSelf = target.getUser().getId().equals(userId);
        if (!isSelf && actor.getRole() != ChatRole.ADMIN) {
            throw new ForbiddenException("Only group admins can remove other members");
        }
        if (target.getUser().getId().equals(target.getGroup().getOwner().getId())) {
            throw new BadRequestException("The group owner cannot be removed from the family chat");
        }

        target.setActive(false);
        target.setRemovedAt(Instant.now());
        participantRepository.save(target);

        eventBroker.disconnectUser(groupId, target.getUser().getId());
        postSystemMessage(actor.getGroup(), actor.getUser(),
                isSelf
                        ? target.getUser().getFullName() + " left the family chat."
                        : actor.getUser().getFullName() + " removed " + target.getUser().getFullName() + ".");
        broadcastGroupUpdate(groupId);
    }

    @Transactional
    public void toggleMute(Long userId, Long groupId, boolean muted) {
        ChatParticipant me = requireActiveParticipant(groupId, userId);
        me.setMuted(muted);
        participantRepository.save(me);
    }

    // -------------------------------------------------------------------------
    // Messages
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public MessagePageDto listMessages(Long userId, Long groupId, Long beforeId, int limit, String search) {
        requireActiveParticipant(groupId, userId);
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        List<ChatMessage> descRows;
        if (StringUtils.hasText(search)) {
            descRows = messageRepository.searchInGroup(groupId, search.trim(), PageRequest.of(0, safeLimit + 1));
        } else {
            descRows = messageRepository.findPageDesc(groupId, beforeId, PageRequest.of(0, safeLimit + 1));
        }

        boolean hasMore = descRows.size() > safeLimit;
        if (hasMore) {
            descRows = new ArrayList<>(descRows.subList(0, safeLimit));
        }
        Collections.reverse(descRows);

        List<ChatMessageDto> dtos = hydrateMessages(descRows, userId);
        Long oldest = dtos.isEmpty() ? null : dtos.get(0).id();
        return new MessagePageDto(dtos, hasMore, oldest);
    }

    @Transactional
    public ChatMessageDto sendMessage(Long userId, Long groupId, SendMessageRequest req) {
        ChatParticipant senderParticipant = requireActiveParticipant(groupId, userId);
        ChatGroup group = senderParticipant.getGroup();

        // Idempotent duplicate prevention
        if (StringUtils.hasText(req.clientMessageId())) {
            Optional<ChatMessage> existing =
                    messageRepository.findByGroupIdAndClientMessageId(groupId, req.clientMessageId().trim());
            if (existing.isPresent()) {
                return hydrateSingle(existing.get(), userId);
            }
        }

        ChatMessage replyTo = null;
        if (req.replyToMessageId() != null) {
            replyTo = messageRepository.findByIdAndGroupId(req.replyToMessageId(), groupId)
                    .orElseThrow(() -> new BadRequestException("Reply target message not found in this group"));
        }

        ChatMessageType type = ChatMessageType.TEXT;
        String content = clean(req.content());
        String sharedType = null;
        Long sharedId = null;
        String sharedMemberName = null;
        String sharedJson = null;

        if (req.forwardedFromMessageId() != null) {
            ChatMessage orig = messageRepository.findByIdAndGroupId(req.forwardedFromMessageId(), groupId)
                    .orElseThrow(() -> new ResourceNotFoundException("Message to forward not found"));
            if (orig.isDeleted()) {
                throw new BadRequestException("Cannot forward a deleted message");
            }
            content = orig.getContent();
        } else if (StringUtils.hasText(req.sharedResourceType()) && req.sharedResourceId() != null) {
            if (!Boolean.TRUE.equals(req.shareConfirmed())) {
                throw new BadRequestException("Please confirm before sharing sensitive health information with the family group.");
            }
            SharedHealthCardDto card = buildSharedHealthCard(userId, req.sharedResourceType(), req.sharedResourceId());
            type = ChatMessageType.HEALTH_SHARE;
            sharedType = card.resourceType();
            sharedId = card.resourceId();
            sharedMemberName = card.memberName();
            sharedJson = toJson(card);
            if (!StringUtils.hasText(content)) {
                content = "Shared " + card.title() + (card.memberName() != null ? " (" + card.memberName() + ")" : "");
            }
        }

        if (!StringUtils.hasText(content)) {
            throw new BadRequestException("Message cannot be empty");
        }

        ChatMessage saved = messageRepository.save(ChatMessage.builder()
                .group(group)
                .sender(senderParticipant.getUser())
                .clientMessageId(clean(req.clientMessageId()))
                .messageType(type)
                .content(content)
                .replyToMessage(replyTo)
                .forwardedFromMessageId(req.forwardedFromMessageId())
                .sharedResourceType(sharedType)
                .sharedResourceId(sharedId)
                .sharedMemberName(sharedMemberName)
                .sharedPayloadJson(sharedJson)
                .build());

        // If sharing a Vault document, also link attachment without duplicating the file!
        if ("VAULT_DOCUMENT".equals(sharedType) && sharedId != null) {
            documentRepository.findByIdAndUserId(sharedId, userId).ifPresent(doc -> {
                attachmentRepository.save(ChatAttachment.builder()
                        .message(saved)
                        .group(group)
                        .uploadedBy(senderParticipant.getUser())
                        .originalFilename(doc.getOriginalFilename())
                        .storedKey(doc.getStorageKey())
                        .contentType(doc.getContentType())
                        .fileSizeBytes(doc.getFileSizeBytes())
                        .vaultDocumentId(doc.getId())
                        .build());
            });
        }

        ChatMessageDto broadcastDto = hydrateSingle(saved, null);
        eventBroker.broadcast(groupId, "message.new", broadcastDto);
        return hydrateSingle(saved, userId);
    }

    @Transactional
    public ChatMessageDto sendAttachment(
            Long userId,
            Long groupId,
            MultipartFile file,
            String caption,
            String clientMessageId,
            Long replyToMessageId
    ) {
        ChatParticipant senderParticipant = requireActiveParticipant(groupId, userId);
        ChatGroup group = senderParticipant.getGroup();

        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Please select a file to upload");
        }
        if (file.getSize() > MAX_ATTACHMENT_BYTES) {
            throw new BadRequestException("File exceeds maximum allowed size of 10 MB");
        }
        String ct = file.getContentType() != null ? file.getContentType().toLowerCase(Locale.ROOT) : "";
        if (!ALLOWED_CONTENT_TYPES.contains(ct)) {
            throw new BadRequestException("Supported formats: JPG, PNG, WebP, GIF, PDF, and TXT");
        }

        ChatMessage replyTo = null;
        if (replyToMessageId != null) {
            replyTo = messageRepository.findByIdAndGroupId(replyToMessageId, groupId)
                    .orElseThrow(() -> new BadRequestException("Reply target message not found"));
        }

        String storedKey = fileStorageService.store(file, "chat/group-" + groupId);
        String origName = StringUtils.hasText(file.getOriginalFilename())
                ? file.getOriginalFilename().replaceAll("[^a-zA-Z0-9._() -]", "_")
                : "attachment";

        ChatMessage msg = messageRepository.save(ChatMessage.builder()
                .group(group)
                .sender(senderParticipant.getUser())
                .clientMessageId(clean(clientMessageId))
                .messageType(ChatMessageType.ATTACHMENT)
                .content(clean(caption))
                .replyToMessage(replyTo)
                .build());

        attachmentRepository.save(ChatAttachment.builder()
                .message(msg)
                .group(group)
                .uploadedBy(senderParticipant.getUser())
                .originalFilename(origName)
                .storedKey(storedKey)
                .contentType(ct)
                .fileSizeBytes(file.getSize())
                .build());

        eventBroker.broadcast(groupId, "message.new", hydrateSingle(msg, null));
        return hydrateSingle(msg, userId);
    }

    @Transactional(readOnly = true)
    public record DownloadableAttachment(ChatAttachment attachment, Resource resource) {}

    @Transactional(readOnly = true)
    public DownloadableAttachment loadAttachment(Long userId, Long groupId, Long attachmentId) {
        requireActiveParticipant(groupId, userId);
        ChatAttachment att = attachmentRepository.findByIdAndGroupId(attachmentId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Attachment not found"));
        Resource res = fileStorageService.load(att.getStoredKey());
        return new DownloadableAttachment(att, res);
    }

    @Transactional(readOnly = true)
    public List<AttachmentDto> listGroupMedia(Long userId, Long groupId) {
        requireActiveParticipant(groupId, userId);
        return attachmentRepository.findAllByGroupIdOrderByIdDesc(groupId).stream()
                .map(this::toAttachmentDto)
                .toList();
    }

    @Transactional
    public ChatMessageDto editMessage(Long userId, Long groupId, Long messageId, EditMessageRequest req) {
        requireActiveParticipant(groupId, userId);
        ChatMessage msg = messageRepository.findByIdAndGroupId(messageId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Message not found"));
        if (!msg.getSender().getId().equals(userId)) {
            throw new ForbiddenException("You can only edit your own messages");
        }
        if (msg.isDeleted()) {
            throw new BadRequestException("Deleted messages cannot be edited");
        }
        msg.setContent(req.content().trim());
        msg.setEdited(true);
        msg.setEditedAt(Instant.now());
        messageRepository.save(msg);

        eventBroker.broadcast(groupId, "message.updated", hydrateSingle(msg, null));
        return hydrateSingle(msg, userId);
    }

    @Transactional
    public ChatMessageDto deleteMessage(Long userId, Long groupId, Long messageId) {
        ChatParticipant me = requireActiveParticipant(groupId, userId);
        ChatMessage msg = messageRepository.findByIdAndGroupId(messageId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Message not found"));
        boolean isOwner = msg.getSender().getId().equals(userId);
        if (!isOwner && me.getRole() != ChatRole.ADMIN) {
            throw new ForbiddenException("You can only delete your own messages");
        }
        msg.setDeleted(true);
        msg.setDeletedAt(Instant.now());
        msg.setContent(null);
        messageRepository.save(msg);

        eventBroker.broadcast(groupId, "message.updated", hydrateSingle(msg, null));
        return hydrateSingle(msg, userId);
    }

    @Transactional
    public ChatMessageDto toggleReaction(Long userId, Long groupId, Long messageId, ReactionRequest req) {
        requireActiveParticipant(groupId, userId);
        ChatMessage msg = messageRepository.findByIdAndGroupId(messageId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Message not found"));
        if (msg.isDeleted()) {
            throw new BadRequestException("Cannot react to a deleted message");
        }
        String emoji = req.emoji().trim();
        Optional<MessageReaction> existing = reactionRepository.findByMessageIdAndUserIdAndEmoji(messageId, userId, emoji);
        if (existing.isPresent()) {
            reactionRepository.delete(existing.get());
        } else {
            reactionRepository.save(MessageReaction.builder()
                    .message(msg)
                    .user(getUser(userId))
                    .emoji(emoji)
                    .build());
        }
        eventBroker.broadcast(groupId, "message.reaction", hydrateSingle(msg, null));
        return hydrateSingle(msg, userId);
    }

    @Transactional
    public void markRead(Long userId, Long groupId, Long lastMessageId) {
        ChatParticipant me = requireActiveParticipant(groupId, userId);
        ChatMessage msg = messageRepository.findByIdAndGroupId(lastMessageId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Message not found"));

        if (me.getLastReadMessageId() == null || lastMessageId > me.getLastReadMessageId()) {
            me.setLastReadMessageId(lastMessageId);
            me.setLastReadAt(Instant.now());
            participantRepository.save(me);
        }

        if (readStatusRepository.findByMessageIdAndUserId(lastMessageId, userId).isEmpty()) {
            readStatusRepository.save(MessageReadStatus.builder()
                    .message(msg)
                    .user(me.getUser())
                    .readAt(Instant.now())
                    .build());
        }

        eventBroker.broadcast(groupId, "message.read", Map.of(
                "groupId", groupId,
                "userId", userId,
                "lastMessageId", lastMessageId
        ));
    }

    // -------------------------------------------------------------------------
    // Smart Family Health Sharing Picker
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public ShareOptionsResponse getShareOptions(Long userId) {
        List<ShareOptionDto> appts = appointmentRepository
                .findAllByUserIdOrderByAppointmentDateAscAppointmentTimeAsc(userId).stream()
                .limit(15)
                .map(a -> new ShareOptionDto(
                        "APPOINTMENT",
                        a.getId(),
                        a.getFamilyMember() != null ? a.getFamilyMember().getFullName() : "Myself",
                        a.getTitle(),
                        a.getAppointmentDate() + " at " + a.getAppointmentTime(),
                        joinNonBlank(a.getDoctorName(), a.getFacilityName())
                ))
                .toList();

        List<ShareOptionDto> meds = medicationRepository
                .findAllByUserIdAndStatus(userId, MedicationStatus.ACTIVE).stream()
                .limit(15)
                .map(m -> new ShareOptionDto(
                        "MEDICATION",
                        m.getId(),
                        m.getFamilyMember() != null ? m.getFamilyMember().getFullName() : "Myself",
                        m.getName() + (m.getStrength() != null ? " " + m.getStrength() : ""),
                        joinNonBlank(m.getDosage(), m.getMealInstruction() != null ? m.getMealInstruction().getLabel() : null),
                        m.getPrescribedBy() != null ? "Prescribed by " + m.getPrescribedBy() : "Active medication"
                ))
                .toList();

        List<ShareOptionDto> metrics = metricReadingRepository
                .findAllByUserIdOrderByRecordedDateDescRecordedTimeDesc(userId).stream()
                .limit(15)
                .map(r -> new ShareOptionDto(
                        "HEALTH_METRIC",
                        r.getId(),
                        r.getFamilyMember() != null ? r.getFamilyMember().getFullName() : "Myself",
                        r.getMetricType().getLabel(),
                        (r.getValueSecondary() != null
                                ? strip(r.getValuePrimary()) + "/" + strip(r.getValueSecondary())
                                : strip(r.getValuePrimary())) + " " + r.getUnit(),
                        "Recorded on " + r.getRecordedDate()
                ))
                .toList();

        List<ShareOptionDto> docs = documentRepository
                .findTop8ByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(d -> new ShareOptionDto(
                        "VAULT_DOCUMENT",
                        d.getId(),
                        d.getFamilyMember() != null ? d.getFamilyMember().getFullName() : "Myself",
                        d.getTitle(),
                        d.getCategory() != null ? d.getCategory().name().replace('_', ' ') : "Document",
                        d.getOriginalFilename()
                ))
                .toList();

        List<ShareOptionDto> summaries = summaryRepository
                .findTop30ByUserIdOrderByCreatedAtDesc(userId).stream()
                .limit(10)
                .map(s -> new ShareOptionDto(
                        "AI_SUMMARY",
                        s.getId(),
                        s.getPatientLabel(),
                        s.getTitle(),
                        s.getSummaryType() != null ? s.getSummaryType().name().replace('_', ' ') : "Health Summary",
                        "Generated " + s.getCreatedAt().toString().substring(0, 10)
                ))
                .toList();

        return new ShareOptionsResponse(appts, meds, metrics, docs, summaries);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private SharedHealthCardDto buildSharedHealthCard(Long userId, String type, Long resourceId) {
        String normalized = type.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "APPOINTMENT" -> {
                Appointment a = appointmentRepository.findByIdAndUserId(resourceId, userId)
                        .orElseThrow(() -> new ResourceNotFoundException("Appointment not found"));
                yield new SharedHealthCardDto(
                        "APPOINTMENT", a.getId(),
                        a.getFamilyMember() != null ? a.getFamilyMember().getFullName() : "Myself",
                        a.getTitle(),
                        a.getAppointmentDate() + " at " + a.getAppointmentTime(),
                        joinNonBlank(a.getDoctorName(), a.getFacilityName(), a.getLocationAddress()),
                        HEALTH_SHARE_DISCLAIMER
                );
            }
            case "MEDICATION" -> {
                Medication m = medicationRepository.findByIdAndUserId(resourceId, userId)
                        .orElseThrow(() -> new ResourceNotFoundException("Medication not found"));
                yield new SharedHealthCardDto(
                        "MEDICATION", m.getId(),
                        m.getFamilyMember() != null ? m.getFamilyMember().getFullName() : "Myself",
                        m.getName() + (m.getStrength() != null ? " " + m.getStrength() : ""),
                        joinNonBlank(m.getDosage(), m.getMealInstruction() != null ? m.getMealInstruction().getLabel() : null),
                        m.getPrescribedBy() != null ? "Prescribed by " + m.getPrescribedBy() : "Active medication",
                        HEALTH_SHARE_DISCLAIMER
                );
            }
            case "HEALTH_METRIC" -> {
                HealthMetricReading r = metricReadingRepository.findByIdAndUserId(resourceId, userId)
                        .orElseThrow(() -> new ResourceNotFoundException("Health metric not found"));
                String val = r.getValueSecondary() != null
                        ? strip(r.getValuePrimary()) + "/" + strip(r.getValueSecondary())
                        : strip(r.getValuePrimary());
                yield new SharedHealthCardDto(
                        "HEALTH_METRIC", r.getId(),
                        r.getFamilyMember() != null ? r.getFamilyMember().getFullName() : "Myself",
                        r.getMetricType().getLabel(),
                        val + " " + r.getUnit(),
                        "Recorded on " + r.getRecordedDate() + (r.getNotes() != null ? " — " + r.getNotes() : ""),
                        HEALTH_SHARE_DISCLAIMER
                );
            }
            case "VAULT_DOCUMENT" -> {
                MedicalDocument d = documentRepository.findByIdAndUserId(resourceId, userId)
                        .orElseThrow(() -> new ResourceNotFoundException("Medical Vault document not found"));
                yield new SharedHealthCardDto(
                        "VAULT_DOCUMENT", d.getId(),
                        d.getFamilyMember() != null ? d.getFamilyMember().getFullName() : "Myself",
                        d.getTitle(),
                        d.getCategory() != null ? d.getCategory().name().replace('_', ' ') : "Medical Document",
                        joinNonBlank(d.getDoctorName(), d.getFacilityName(), d.getOriginalFilename()),
                        HEALTH_SHARE_DISCLAIMER
                );
            }
            case "AI_SUMMARY" -> {
                HealthSummary s = summaryRepository.findByIdAndUserId(resourceId, userId)
                        .orElseThrow(() -> new ResourceNotFoundException("Health summary not found"));
                yield new SharedHealthCardDto(
                        "AI_SUMMARY", s.getId(),
                        s.getPatientLabel(),
                        s.getTitle(),
                        s.getSummaryType() != null ? s.getSummaryType().name().replace('_', ' ') : "Health Summary",
                        "Generated summary shared for family reference.",
                        HEALTH_SHARE_DISCLAIMER
                );
            }
            default -> throw new BadRequestException("Unsupported health share type: " + type);
        };
    }

    private void ensureDefaultGroupExists(Long userId) {
        if (!participantRepository.findAllByUserIdAndActiveTrueOrderByIdAsc(userId).isEmpty()) {
            return;
        }
        Optional<ChatGroup> owned = groupRepository.findFirstByOwnerIdAndActiveTrueOrderByIdAsc(userId);
        if (owned.isPresent()) {
            ChatGroup g = owned.get();
            Optional<ChatParticipant> existing = participantRepository.findByGroupIdAndUserId(g.getId(), userId);
            if (existing.isEmpty()) {
                participantRepository.save(ChatParticipant.builder()
                        .group(g)
                        .user(getUser(userId))
                        .role(ChatRole.ADMIN)
                        .active(true)
                        .build());
            }
            return;
        }
        User owner = getUser(userId);
        ChatGroup group = groupRepository.save(ChatGroup.builder()
                .owner(owner)
                .name(owner.getFullName() + "'s Family Chat")
                .description("Private group chat for family updates, reminders, and shared health records.")
                .inviteCode(generateInviteCode())
                .active(true)
                .build());
        participantRepository.save(ChatParticipant.builder()
                .group(group)
                .user(owner)
                .role(ChatRole.ADMIN)
                .active(true)
                .build());
        postSystemMessage(group, owner, "Welcome to " + group.getName() + "! Share your invite code or add family members by email to chat in real time.");
    }

    private void postSystemMessage(ChatGroup group, User actor, String text) {
        ChatMessage sys = messageRepository.save(ChatMessage.builder()
                .group(group)
                .sender(actor)
                .messageType(ChatMessageType.SYSTEM)
                .content(text)
                .build());
        eventBroker.broadcast(group.getId(), "message.new", hydrateSingle(sys, null));
    }

    private void broadcastGroupUpdate(Long groupId) {
        eventBroker.broadcast(groupId, "group.updated", Map.of("groupId", groupId));
    }

    public ChatParticipant requireActiveParticipant(Long groupId, Long userId) {
        return participantRepository.findByGroupIdAndUserIdAndActiveTrue(groupId, userId)
                .orElseThrow(() -> new ForbiddenException("You do not have access to this family chat"));
    }

    private ChatParticipant requireAdmin(Long groupId, Long userId) {
        ChatParticipant p = requireActiveParticipant(groupId, userId);
        if (p.getRole() != ChatRole.ADMIN) {
            throw new ForbiddenException("Only group admins can perform this action");
        }
        return p;
    }

    private ChatMessageDto hydrateSingle(ChatMessage msg, Long currentUserId) {
        return hydrateMessages(List.of(msg), currentUserId).get(0);
    }

    private List<ChatMessageDto> hydrateMessages(List<ChatMessage> messages, Long currentUserId) {
        if (messages.isEmpty()) return List.of();
        List<Long> ids = messages.stream().map(ChatMessage::getId).toList();

        Map<Long, List<AttachmentDto>> attachmentsByMsg = attachmentRepository.findAllByMessageIdIn(ids).stream()
                .collect(Collectors.groupingBy(
                        a -> a.getMessage().getId(),
                        Collectors.mapping(this::toAttachmentDto, Collectors.toList())
                ));

        Map<Long, List<MessageReaction>> reactionsByMsg = reactionRepository.findAllByMessageIdIn(ids).stream()
                .collect(Collectors.groupingBy(r -> r.getMessage().getId()));

        Map<Long, Long> readCounts = readStatusRepository.findAllByMessageIdIn(ids).stream()
                .collect(Collectors.groupingBy(rs -> rs.getMessage().getId(), Collectors.counting()));

        List<ChatMessageDto> out = new ArrayList<>();
        for (ChatMessage m : messages) {
            List<ReactionSummaryDto> reactionDtos = new ArrayList<>();
            Map<String, List<MessageReaction>> byEmoji = reactionsByMsg.getOrDefault(m.getId(), List.of())
                    .stream().collect(Collectors.groupingBy(MessageReaction::getEmoji, LinkedHashMap::new, Collectors.toList()));
            for (Map.Entry<String, List<MessageReaction>> e : byEmoji.entrySet()) {
                boolean mine = currentUserId != null && e.getValue().stream().anyMatch(r -> r.getUser().getId().equals(currentUserId));
                List<String> names = e.getValue().stream().map(r -> r.getUser().getFullName()).toList();
                reactionDtos.add(new ReactionSummaryDto(e.getKey(), e.getValue().size(), mine, names));
            }

            ReplyPreviewDto replyDto = null;
            if (m.getReplyToMessage() != null) {
                ChatMessage rp = m.getReplyToMessage();
                replyDto = new ReplyPreviewDto(
                        rp.getId(),
                        rp.getSender().getFullName(),
                        rp.isDeleted() ? "This message was deleted" : truncate(rp.getContent(), 90),
                        rp.isDeleted()
                );
            }

            SharedHealthCardDto sharedCard = null;
            if (StringUtils.hasText(m.getSharedPayloadJson()) && !m.isDeleted()) {
                sharedCard = fromJson(m.getSharedPayloadJson());
            }

            out.add(new ChatMessageDto(
                    m.getId(),
                    m.getGroup().getId(),
                    m.getClientMessageId(),
                    m.getSender().getId(),
                    m.getSender().getFullName(),
                    m.getSender().getProfileImageUrl(),
                    currentUserId != null && m.getSender().getId().equals(currentUserId),
                    m.getMessageType(),
                    m.isDeleted() ? null : m.getContent(),
                    replyDto,
                    m.getForwardedFromMessageId(),
                    m.isDeleted() ? List.of() : attachmentsByMsg.getOrDefault(m.getId(), List.of()),
                    sharedCard,
                    m.isDeleted() ? List.of() : reactionDtos,
                    readCounts.getOrDefault(m.getId(), 0L).intValue(),
                    m.isEdited(),
                    m.getEditedAt(),
                    m.isDeleted(),
                    m.getDeletedAt(),
                    m.getCreatedAt()
            ));
        }
        return out;
    }

    private AttachmentDto toAttachmentDto(ChatAttachment a) {
        return new AttachmentDto(
                a.getId(),
                a.getOriginalFilename(),
                a.getContentType(),
                a.getFileSizeBytes(),
                a.getVaultDocumentId(),
                a.getContentType() != null && a.getContentType().startsWith("image/"),
                a.getCreatedAt(),
                a.getUploadedBy() != null ? a.getUploadedBy().getFullName() : ""
        );
    }

    private String buildPreviewText(ChatMessage m) {
        if (m.isDeleted()) return "Message deleted";
        if (m.getMessageType() == ChatMessageType.ATTACHMENT && !StringUtils.hasText(m.getContent())) return "Attachment";
        if (m.getMessageType() == ChatMessageType.HEALTH_SHARE) return "Shared health update";
        return truncate(m.getContent(), 60);
    }

    private User getUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private String generateInviteCode() {
        StringBuilder sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            sb.append(INVITE_ALPHABET.charAt(RANDOM.nextInt(INVITE_ALPHABET.length())));
        }
        return sb.toString();
    }

    private boolean isSafeImageUrl(String url) {
        return url.startsWith("https://") || url.startsWith("http://") || url.startsWith("/")
                || url.matches("^data:image/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$");
    }

    private String toJson(SharedHealthCardDto card) {
        try {
            return jsonMapper.writeValueAsString(card);
        } catch (Exception e) {
            return null;
        }
    }

    private SharedHealthCardDto fromJson(String json) {
        try {
            return jsonMapper.readValue(json, SharedHealthCardDto.class);
        } catch (Exception e) {
            return null;
        }
    }

    private String strip(java.math.BigDecimal bd) {
        return bd == null ? "" : bd.stripTrailingZeros().toPlainString();
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private String joinNonBlank(String... parts) {
        return Arrays.stream(parts).filter(StringUtils::hasText).collect(Collectors.joining(" · "));
    }

    private String clean(String v) {
        return StringUtils.hasText(v) ? v.trim() : null;
    }
}
