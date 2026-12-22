package com.famcura.repository;

import com.famcura.entity.MedicationSchedule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface MedicationScheduleRepository extends JpaRepository<MedicationSchedule, Long> {

    List<MedicationSchedule> findAllByMedicationIdOrderByTimeOfDayAsc(Long medicationId);

    List<MedicationSchedule> findAllByMedicationIdInAndEnabledTrueOrderByTimeOfDayAsc(Collection<Long> medicationIds);

    List<MedicationSchedule> findAllByMedicationIdInOrderByTimeOfDayAsc(Collection<Long> medicationIds);

    void deleteAllByMedicationId(Long medicationId);
}
