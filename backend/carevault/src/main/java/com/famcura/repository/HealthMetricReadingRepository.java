package com.famcura.repository;

import com.famcura.entity.HealthMetricReading;
import com.famcura.entity.HealthMetricType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface HealthMetricReadingRepository
        extends JpaRepository<HealthMetricReading, Long>, JpaSpecificationExecutor<HealthMetricReading> {

    Optional<HealthMetricReading> findByIdAndUserId(Long id, Long userId);

    List<HealthMetricReading> findAllByUserIdOrderByRecordedDateDescRecordedTimeDesc(Long userId);

    List<HealthMetricReading> findAllByUserIdAndMetricTypeAndUnitAndRecordedDateBetweenOrderByRecordedDateAscRecordedTimeAsc(
            Long userId,
            HealthMetricType metricType,
            String unit,
            LocalDate from,
            LocalDate to
    );
}
