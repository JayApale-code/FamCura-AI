package com.famcura.repository;

import com.famcura.entity.EmergencyCard;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EmergencyCardRepository extends JpaRepository<EmergencyCard, Long> {

    Optional<EmergencyCard> findByFamilyMemberIdAndUserId(Long familyMemberId, Long userId);

    Optional<EmergencyCard> findByShareTokenAndEnabledTrue(String shareToken);

    List<EmergencyCard> findAllByUserId(Long userId);
}
