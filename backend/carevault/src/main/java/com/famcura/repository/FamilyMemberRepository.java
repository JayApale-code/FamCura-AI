package com.famcura.repository;

import com.famcura.entity.FamilyMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FamilyMemberRepository extends JpaRepository<FamilyMember, Long> {

    List<FamilyMember> findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(Long userId);

    Optional<FamilyMember> findByIdAndUserIdAndActiveTrue(Long id, Long userId);

    long countByUserIdAndActiveTrue(Long userId);

    Optional<FamilyMember> findFirstByUserIdAndActiveTrueOrderByCreatedAtAsc(Long userId);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE FamilyMember fm SET fm.primaryMember = false "
            + "WHERE fm.user.id = :userId AND fm.active = true AND fm.primaryMember = true "
            + "AND (:excludeId IS NULL OR fm.id <> :excludeId)")
    int clearPrimaryForUser(@Param("userId") Long userId, @Param("excludeId") Long excludeId);
}
