package com.famcura.repository;

import com.famcura.entity.ChatAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ChatAttachmentRepository extends JpaRepository<ChatAttachment, Long> {

    List<ChatAttachment> findAllByMessageIdIn(Collection<Long> messageIds);

    List<ChatAttachment> findAllByGroupIdOrderByIdDesc(Long groupId);

    Optional<ChatAttachment> findByIdAndGroupId(Long id, Long groupId);
}
