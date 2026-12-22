package com.famcura.repository;

import com.famcura.entity.DocumentCategory;
import com.famcura.entity.MedicalDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MedicalDocumentRepository
        extends JpaRepository<MedicalDocument, Long>, JpaSpecificationExecutor<MedicalDocument> {

    Optional<MedicalDocument> findByIdAndUserId(Long id, Long userId);

    Optional<MedicalDocument> findFirstByUserIdAndSha256Hash(Long userId, String sha256Hash);

    long countByUserId(Long userId);

    long countByUserIdAndFamilyMemberIsNull(Long userId);

    long countByUserIdAndCategoryIn(Long userId, Collection<DocumentCategory> categories);

    long countByUserIdAndCreatedAtAfter(Long userId, Instant after);

    @Query("SELECT COUNT(DISTINCT d.familyMember.id) FROM MedicalDocument d "
            + "WHERE d.user.id = :userId AND d.familyMember IS NOT NULL AND d.familyMember.active = true")
    long countDistinctActiveFamilyMembersWithDocuments(@Param("userId") Long userId);

    @Query("SELECT d.familyMember.id, COUNT(d) FROM MedicalDocument d "
            + "WHERE d.user.id = :userId AND d.familyMember IS NOT NULL "
            + "GROUP BY d.familyMember.id")
    List<Object[]> countDocumentsGroupedByFamilyMember(@Param("userId") Long userId);

    List<MedicalDocument> findTop8ByUserIdOrderByCreatedAtDesc(Long userId);

    List<MedicalDocument> findAllByUserIdOrderByDocumentDateDescCreatedAtDesc(Long userId);

    List<MedicalDocument> findAllByUserIdAndFamilyMemberIsNullOrderByDocumentDateDescCreatedAtDesc(Long userId);

    List<MedicalDocument> findAllByUserIdAndFamilyMemberIdOrderByDocumentDateDescCreatedAtDesc(
            Long userId,
            Long familyMemberId
    );

    Page<MedicalDocument> findAllByUserId(Long userId, Pageable pageable);
}
