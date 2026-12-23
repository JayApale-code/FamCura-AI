package com.famcura.repository;

import com.famcura.entity.AppointmentReminder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AppointmentReminderRepository extends JpaRepository<AppointmentReminder, Long> {

    Optional<AppointmentReminder> findByIdAndUserId(Long id, Long userId);

    @Query("SELECT r FROM AppointmentReminder r WHERE r.appointment.id = :appointmentId AND r.minutesBefore = :minutesBefore")
    Optional<AppointmentReminder> findByAppointmentIdAndMinutesBefore(
            @Param("appointmentId") Long appointmentId,
            @Param("minutesBefore") int minutesBefore
    );

    @Query("SELECT r FROM AppointmentReminder r WHERE r.appointment.id = :appointmentId ORDER BY r.minutesBefore DESC")
    List<AppointmentReminder> findAllByAppointmentIdOrderByMinutesBeforeDesc(@Param("appointmentId") Long appointmentId);

    List<AppointmentReminder> findTop100ByUserIdOrderByScheduledForUtcDesc(Long userId);

    @Query("SELECT r FROM AppointmentReminder r WHERE r.user.id = :userId AND r.enabled = true "
            + "AND r.status IN :statuses AND r.scheduledForUtc <= :now ORDER BY r.scheduledForUtc DESC")
    List<AppointmentReminder> findActiveDueForUser(
            @Param("userId") Long userId,
            @Param("statuses") Collection<String> statuses,
            @Param("now") Instant now
    );

    @Query("SELECT r FROM AppointmentReminder r WHERE r.enabled = true AND r.pushSent = false "
            + "AND r.status IN :statuses AND r.scheduledForUtc <= :now")
    List<AppointmentReminder> findPendingPushDeliveries(
            @Param("statuses") Collection<String> statuses,
            @Param("now") Instant now
    );
}
