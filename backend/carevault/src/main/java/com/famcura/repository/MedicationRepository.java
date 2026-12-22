package com.famcura.repository;

import com.famcura.entity.Medication;
import com.famcura.entity.MedicationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MedicationRepository
        extends JpaRepository<Medication, Long>, JpaSpecificationExecutor<Medication> {

    Optional<Medication> findByIdAndUserId(Long id, Long userId);

    List<Medication> findAllByUserIdOrderByNameAsc(Long userId);

    List<Medication> findAllByUserIdAndStatus(Long userId, MedicationStatus status);

    List<Medication> findAllByStatusAndRemindersEnabledTrue(MedicationStatus status);

    long countByUserIdAndStatus(Long userId, MedicationStatus status);

    long countByUserIdAndStatusAndFamilyMemberIsNull(Long userId, MedicationStatus status);

    @Query("SELECT m.familyMember.id, COUNT(m) FROM Medication m "
            + "WHERE m.user.id = :userId AND m.status = :status AND m.familyMember IS NOT NULL "
            + "GROUP BY m.familyMember.id")
    List<Object[]> countByStatusGroupedByFamilyMember(
            @Param("userId") Long userId,
            @Param("status") MedicationStatus status
    );

    @Query("SELECT m FROM Medication m LEFT JOIN FETCH m.familyMember LEFT JOIN FETCH m.prescriptionDocument "
            + "WHERE m.id = :id AND m.user.id = :userId")
    Optional<Medication> findDetailedByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

    List<Medication> findAllByStatus(MedicationStatus status);
}
