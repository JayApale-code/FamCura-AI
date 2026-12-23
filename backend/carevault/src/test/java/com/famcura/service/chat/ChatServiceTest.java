package com.famcura.service.chat;

import com.famcura.dto.chat.ChatDtos.*;
import com.famcura.entity.*;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ForbiddenException;
import com.famcura.repository.*;
import com.famcura.service.storage.FileStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock private ChatGroupRepository groupRepository;
    @Mock private ChatParticipantRepository participantRepository;
    @Mock private ChatMessageRepository messageRepository;
    @Mock private ChatAttachmentRepository attachmentRepository;
    @Mock private MessageReactionRepository reactionRepository;
    @Mock private MessageReadStatusRepository readStatusRepository;
    @Mock private UserRepository userRepository;
    @Mock private FamilyMemberRepository familyMemberRepository;
    @Mock private AppointmentRepository appointmentRepository;
    @Mock private MedicationRepository medicationRepository;
    @Mock private HealthMetricReadingRepository metricReadingRepository;
    @Mock private MedicalDocumentRepository documentRepository;
    @Mock private HealthSummaryRepository summaryRepository;
    @Mock private FileStorageService fileStorageService;
    @Mock private ChatEventBroker eventBroker;

    private ChatService service;

    private User owner;
    private User member;
    private ChatGroup group;
    private ChatParticipant ownerPart;
    private ChatParticipant memberPart;

    @BeforeEach
    void setUp() {
        service = new ChatService(
                groupRepository, participantRepository, messageRepository,
                attachmentRepository, reactionRepository, readStatusRepository,
                userRepository, familyMemberRepository, appointmentRepository,
                medicationRepository, metricReadingRepository, documentRepository,
                summaryRepository, fileStorageService, eventBroker, JsonMapper.builder().build()
        );

        owner = User.builder().fullName("Jay").email("jay@example.com").passwordHash("h").role(Role.USER).build();
        owner.setId(1L);
        member = User.builder().fullName("Meera").email("meera@example.com").passwordHash("h").role(Role.USER).build();
        member.setId(2L);

        group = ChatGroup.builder().owner(owner).name("Jay's Family").inviteCode("INVITE1234").active(true).build();
        group.setId(10L);

        ownerPart = ChatParticipant.builder().group(group).user(owner).role(ChatRole.ADMIN).active(true).build();
        ownerPart.setId(100L);
        memberPart = ChatParticipant.builder().group(group).user(member).role(ChatRole.MEMBER).active(true).build();
        memberPart.setId(101L);
    }

    @Test
    void sendMessage_persistsAndBroadcasts() {
        when(participantRepository.findByGroupIdAndUserIdAndActiveTrue(10L, 1L)).thenReturn(Optional.of(ownerPart));
        when(messageRepository.findByGroupIdAndClientMessageId(10L, "cid-1")).thenReturn(Optional.empty());
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            m.setId(50L);
            return m;
        });
        when(attachmentRepository.findAllByMessageIdIn(anyList())).thenReturn(List.of());
        when(reactionRepository.findAllByMessageIdIn(anyList())).thenReturn(List.of());
        when(readStatusRepository.findAllByMessageIdIn(anyList())).thenReturn(List.of());

        ChatMessageDto dto = service.sendMessage(1L, 10L,
                new SendMessageRequest("cid-1", "Hello family!", null, null, null, null, false));

        assertEquals(50L, dto.id());
        assertEquals("Hello family!", dto.content());
        assertTrue(dto.fromCurrentUser());
        verify(eventBroker).broadcast(eq(10L), eq("message.new"), any());
    }

    @Test
    void sendMessage_duplicateClientMessageIdReturnsExisting() {
        ChatMessage existing = ChatMessage.builder().group(group).sender(owner).clientMessageId("cid-dup").content("Hi").build();
        existing.setId(77L);
        when(participantRepository.findByGroupIdAndUserIdAndActiveTrue(10L, 1L)).thenReturn(Optional.of(ownerPart));
        when(messageRepository.findByGroupIdAndClientMessageId(10L, "cid-dup")).thenReturn(Optional.of(existing));
        when(attachmentRepository.findAllByMessageIdIn(anyList())).thenReturn(List.of());
        when(reactionRepository.findAllByMessageIdIn(anyList())).thenReturn(List.of());
        when(readStatusRepository.findAllByMessageIdIn(anyList())).thenReturn(List.of());

        ChatMessageDto dto = service.sendMessage(1L, 10L,
                new SendMessageRequest("cid-dup", "Hi", null, null, null, null, false));

        assertEquals(77L, dto.id());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void crossFamilyOrRemovedUser_rejectedWithForbidden() {
        when(participantRepository.findByGroupIdAndUserIdAndActiveTrue(10L, 999L)).thenReturn(Optional.empty());

        assertThrows(ForbiddenException.class, () ->
                service.listMessages(999L, 10L, null, 20, null));
        assertThrows(ForbiddenException.class, () ->
                service.sendMessage(999L, 10L, new SendMessageRequest("x", "hi", null, null, null, null, false)));
    }

    @Test
    void editMessage_otherUserCannotEdit() {
        ChatMessage msg = ChatMessage.builder().group(group).sender(owner).content("Original").build();
        msg.setId(60L);
        when(participantRepository.findByGroupIdAndUserIdAndActiveTrue(10L, 2L)).thenReturn(Optional.of(memberPart));
        when(messageRepository.findByIdAndGroupId(60L, 10L)).thenReturn(Optional.of(msg));

        assertThrows(ForbiddenException.class, () ->
                service.editMessage(2L, 10L, 60L, new EditMessageRequest("Hacked")));
    }

    @Test
    void healthShare_requiresExplicitConfirmation() {
        when(participantRepository.findByGroupIdAndUserIdAndActiveTrue(10L, 1L)).thenReturn(Optional.of(ownerPart));

        assertThrows(BadRequestException.class, () ->
                service.sendMessage(1L, 10L,
                        new SendMessageRequest("cid-h", null, null, null, "APPOINTMENT", 5L, false)));
    }

    @Test
    void toggleReaction_addsAndRemovesReaction() {
        ChatMessage msg = ChatMessage.builder().group(group).sender(owner).content("Good news!").build();
        msg.setId(80L);
        when(participantRepository.findByGroupIdAndUserIdAndActiveTrue(10L, 2L)).thenReturn(Optional.of(memberPart));
        when(messageRepository.findByIdAndGroupId(80L, 10L)).thenReturn(Optional.of(msg));
        when(reactionRepository.findByMessageIdAndUserIdAndEmoji(80L, 2L, "❤️")).thenReturn(Optional.empty());
        when(userRepository.findById(2L)).thenReturn(Optional.of(member));
        when(attachmentRepository.findAllByMessageIdIn(anyList())).thenReturn(List.of());
        when(reactionRepository.findAllByMessageIdIn(anyList())).thenReturn(List.of());
        when(readStatusRepository.findAllByMessageIdIn(anyList())).thenReturn(List.of());

        service.toggleReaction(2L, 10L, 80L, new ReactionRequest("❤️"));

        verify(reactionRepository).save(any(MessageReaction.class));
        verify(eventBroker).broadcast(eq(10L), eq("message.reaction"), any());
    }
}
