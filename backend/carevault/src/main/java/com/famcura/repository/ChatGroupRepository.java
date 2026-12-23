package com.famcura.repository;

import com.famcura.entity.ChatGroup;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ChatGroupRepository extends JpaRepository<ChatGroup, Long> {

    Optional<ChatGroup> findFirstByOwnerIdAndActiveTrueOrderByIdAsc(Long ownerId);

    Optional<ChatGroup> findByInviteCodeAndActiveTrue(String inviteCode);

    Optional<ChatGroup> findByIdAndActiveTrue(Long id);
}
