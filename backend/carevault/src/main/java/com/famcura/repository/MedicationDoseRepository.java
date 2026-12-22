package com.famcura.repository;

import com.famcura.entity.DoseStatus;
import com.famcura.entity.MedicationDose;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MedicationDoseRepository
        extends JpaRepository<MedicationDose, Long>, JpaSpecificationExecutor<MedicationDose> {

    Optional<MedicationDose> findByIdAndUserId(Long id, Long userId);

    Optional<MedicationDose> findByMedicationIdAndScheduledDateAndScheduledTime(
            Long medicationId,
            LocalDate scheduledDate,
            LocalTime scheduledTime
    );

    List<MedicationDose> findAllByUserIdAndScheduledDateBetweenOrderByScheduledDateAscScheduledTimeAsc(
            Long userId,
            LocalDate startDate,
            LocalDate endDate
    );

    List<MedicationDose> findAllByUserIdAndScheduledDateOrderByScheduledTimeAsc(Long userId, LocalDate date);

    List<MedicationDose> findAllByMedicationIdOrderByScheduledDateDescScheduledTimeDesc(Long medicationId, Pageable pageable);

    List<MedicationDose> findAllByUserIdAndScheduledDateBetweenAndFamilyMemberIsNull(
            Long userId, LocalDate start, LocalDate end
    );

    List<MedicationDose> findAllByUserIdAndScheduledDateBetweenAndFamilyMemberId(
            Long userId, LocalDate start, LocalDate end, Long familyMemberId
    );

    long countByUserIdAndScheduledDateAndStatus(Long userId, LocalDate date, DoseStatus status);

    long countByUserIdAndScheduledDateAndStatusIn(Long userId, LocalDate date, Collection<DoseStatus> statuses);

    @Query("SELECT d FROM MedicationDose d "
            + "WHERE d.status IN :statuses AND d.scheduledAtUtc <= :cutoff")
    List<MedicationDose> findActionablePastCutoff(
            @Param("statuses") Collection<DoseStatus> statuses,
            @Param("cutoff") Instant cutoff
    );

    Page<MedicationDose> findAllByUserIdOrderByScheduledDateDescScheduledTimeDesc(Long userId, Pageable pageable);
}
