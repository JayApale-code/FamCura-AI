package com.famcura.repository;

import com.famcura.entity.HealthSummary;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface HealthSummaryRepository extends JpaRepository<HealthSummary, Long> {

    Optional<HealthSummary> findByIdAndUserId(Long id, Long userId);

    List<HealthSummary> findTop30ByUserIdOrderByCreatedAtDesc(Long userId);

    List<HealthSummary> findTop30ByUserIdAndFamilyMemberScopeOrderByCreatedAtDesc(
            Long userId,
            String familyMemberScope
    );

    Optional<HealthSummary> findFirstByUserIdAndFamilyMemberScopeOrderByCreatedAtDesc(
            Long userId,
            String familyMemberScope
    );
}
