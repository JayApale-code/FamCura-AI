package com.famcura.repository;

import com.famcura.entity.ChatMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    Optional<ChatMessage> findByIdAndGroupId(Long id, Long groupId);

    Optional<ChatMessage> findByGroupIdAndClientMessageId(Long groupId, String clientMessageId);

    Optional<ChatMessage> findFirstByGroupIdOrderByIdDesc(Long groupId);

    @Query("SELECT m FROM ChatMessage m WHERE m.group.id = :groupId "
            + "AND (:beforeId IS NULL OR m.id < :beforeId) "
            + "ORDER BY m.id DESC")
    List<ChatMessage> findPageDesc(
            @Param("groupId") Long groupId,
            @Param("beforeId") Long beforeId,
            Pageable pageable
    );

    @Query("SELECT m FROM ChatMessage m WHERE m.group.id = :groupId "
            + "AND m.deleted = false "
            + "AND LOWER(COALESCE(m.content, '')) LIKE LOWER(CONCAT('%', :query, '%')) "
            + "ORDER BY m.id DESC")
    List<ChatMessage> searchInGroup(
            @Param("groupId") Long groupId,
            @Param("query") String query,
            Pageable pageable
    );

    @Query("SELECT COUNT(m) FROM ChatMessage m WHERE m.group.id = :groupId "
            + "AND m.deleted = false "
            + "AND m.sender.id <> :userId "
            + "AND (:lastReadId IS NULL OR m.id > :lastReadId)")
    long countUnreadForUser(
            @Param("groupId") Long groupId,
            @Param("userId") Long userId,
            @Param("lastReadId") Long lastReadId
    );
}
