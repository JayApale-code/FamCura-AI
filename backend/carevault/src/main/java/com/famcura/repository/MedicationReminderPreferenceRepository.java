package com.famcura.repository;

import com.famcura.entity.MedicationReminderPreference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MedicationReminderPreferenceRepository extends JpaRepository<MedicationReminderPreference, Long> {

    Optional<MedicationReminderPreference> findByUserId(Long userId);
}
