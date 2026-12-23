package com.famcura.repository;

import com.famcura.entity.ChatParticipant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ChatParticipantRepository extends JpaRepository<ChatParticipant, Long> {

    List<ChatParticipant> findAllByUserIdAndActiveTrueOrderByIdAsc(Long userId);

    List<ChatParticipant> findAllByGroupIdAndActiveTrueOrderByRoleAscIdAsc(Long groupId);

    Optional<ChatParticipant> findByGroupIdAndUserIdAndActiveTrue(Long groupId, Long userId);

    Optional<ChatParticipant> findByGroupIdAndUserId(Long groupId, Long userId);

    Optional<ChatParticipant> findByIdAndGroupIdAndActiveTrue(Long id, Long groupId);

    long countByGroupIdAndActiveTrue(Long groupId);
}
