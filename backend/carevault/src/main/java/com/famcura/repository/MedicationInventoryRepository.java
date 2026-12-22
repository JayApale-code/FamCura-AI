package com.famcura.repository;

import com.famcura.entity.MedicationInventory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MedicationInventoryRepository extends JpaRepository<MedicationInventory, Long> {

    Optional<MedicationInventory> findByMedicationId(Long medicationId);

    List<MedicationInventory> findAllByMedicationIdIn(Collection<Long> medicationIds);
}
