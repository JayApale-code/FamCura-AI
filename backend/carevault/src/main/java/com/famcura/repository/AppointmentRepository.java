package com.famcura.repository;

import com.famcura.entity.Appointment;
import com.famcura.entity.AppointmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AppointmentRepository
        extends JpaRepository<Appointment, Long>, JpaSpecificationExecutor<Appointment> {

    Optional<Appointment> findByIdAndUserId(Long id, Long userId);

    List<Appointment> findAllByUserIdOrderByAppointmentDateAscAppointmentTimeAsc(Long userId);

    List<Appointment> findAllByUserIdAndAppointmentDateBetweenOrderByAppointmentDateAscAppointmentTimeAsc(
            Long userId,
            LocalDate from,
            LocalDate to
    );

    long countByUserIdAndStatus(Long userId, AppointmentStatus status);
}
