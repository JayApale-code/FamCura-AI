package com.famcura.repository;

import com.famcura.entity.MessageReadStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MessageReadStatusRepository extends JpaRepository<MessageReadStatus, Long> {

    List<MessageReadStatus> findAllByMessageIdIn(Collection<Long> messageIds);

    Optional<MessageReadStatus> findByMessageIdAndUserId(Long messageId, Long userId);
}
