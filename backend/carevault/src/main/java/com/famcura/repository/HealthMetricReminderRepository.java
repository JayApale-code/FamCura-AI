package com.famcura.repository;

import com.famcura.entity.HealthMetricReminder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface HealthMetricReminderRepository extends JpaRepository<HealthMetricReminder, Long> {

    Optional<HealthMetricReminder> findByIdAndUserId(Long id, Long userId);

    List<HealthMetricReminder> findAllByUserIdOrderByReminderTimeAsc(Long userId);

    List<HealthMetricReminder> findAllByUserIdAndEnabledTrueAndNextDueAtUtcLessThanEqual(Long userId, Instant cutoff);
}
