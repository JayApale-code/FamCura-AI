package com.famcura.repository;

import com.famcura.entity.MedicationReminder;
import com.famcura.entity.ReminderStatus;
import com.famcura.entity.ReminderType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MedicationReminderRepository extends JpaRepository<MedicationReminder, Long> {

    Optional<MedicationReminder> findByIdAndUserId(Long id, Long userId);

    Optional<MedicationReminder> findByDoseIdAndReminderType(Long doseId, ReminderType reminderType);

    List<MedicationReminder> findAllByDoseId(Long doseId);

    List<MedicationReminder> findAllByMedicationIdAndStatusIn(Long medicationId, Collection<ReminderStatus> statuses);

    @Query("SELECT r FROM MedicationReminder r "
            + "WHERE r.dose.schedule.id = :scheduleId AND r.status IN :statuses")
    List<MedicationReminder> findAllByScheduleIdAndStatusIn(
            @Param("scheduleId") Long scheduleId,
            @Param("statuses") Collection<ReminderStatus> statuses
    );

    @Query("SELECT r FROM MedicationReminder r "
            + "WHERE r.user.id = :userId "
            + "AND r.status IN :statuses "
            + "AND r.scheduledForUtc > :now "
            + "ORDER BY r.scheduledForUtc ASC")
    List<MedicationReminder> findUpcomingForUser(
            @Param("userId") Long userId,
            @Param("statuses") Collection<ReminderStatus> statuses,
            @Param("now") Instant now
    );

    @Query("SELECT r FROM MedicationReminder r "
            + "WHERE r.user.id = :userId "
            + "AND r.status IN :statuses "
            + "AND r.scheduledForUtc <= :now "
            + "ORDER BY r.scheduledForUtc DESC")
    List<MedicationReminder> findActiveDueForUser(
            @Param("userId") Long userId,
            @Param("statuses") Collection<ReminderStatus> statuses,
            @Param("now") Instant now
    );

    List<MedicationReminder> findTop100ByUserIdOrderByScheduledForUtcDesc(Long userId);

    @Query("SELECT r FROM MedicationReminder r "
            + "WHERE r.status IN :statuses AND r.pushSent = false AND r.channelPush = true "
            + "AND r.scheduledForUtc <= :now")
    List<MedicationReminder> findPendingPushDeliveries(
            @Param("statuses") Collection<ReminderStatus> statuses,
            @Param("now") Instant now
    );

    @Query("SELECT r FROM MedicationReminder r "
            + "WHERE r.status = com.famcura.entity.ReminderStatus.PENDING "
            + "AND r.scheduledForUtc <= :now")
    List<MedicationReminder> findPendingDue(@Param("now") Instant now);
}
