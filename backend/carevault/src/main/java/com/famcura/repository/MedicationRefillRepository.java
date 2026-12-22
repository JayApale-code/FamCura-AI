package com.famcura.repository;

import com.famcura.entity.MedicationRefill;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MedicationRefillRepository extends JpaRepository<MedicationRefill, Long> {

    List<MedicationRefill> findTop50ByMedicationIdAndUserIdOrderByOccurredAtDesc(Long medicationId, Long userId);

    List<MedicationRefill> findTop50ByUserIdOrderByOccurredAtDesc(Long userId);
}
