package com.famcura.repository;

import com.famcura.entity.SavedDoctor;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SavedDoctorRepository extends JpaRepository<SavedDoctor, Long> {

    Optional<SavedDoctor> findByIdAndUserId(Long id, Long userId);

    List<SavedDoctor> findAllByUserIdOrderByDoctorNameAsc(Long userId);
}
