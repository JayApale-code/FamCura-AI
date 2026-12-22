package com.famcura.service.medication;

import com.famcura.entity.DoseStatus;
import com.famcura.entity.Medication;
import com.famcura.entity.MedicationDose;
import com.famcura.entity.MedicationSchedule;
import com.famcura.entity.MedicationStatus;
import com.famcura.entity.User;
import com.famcura.repository.MedicationDoseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MedicationScheduleEngineTest {

    @Mock
    private MedicationDoseRepository doseRepository;

    @InjectMocks
    private MedicationScheduleEngine engine;

    @Test
    void resolveZoneId_handlesInvalidZoneGracefully() {
        assertThat(MedicationScheduleEngine.resolveZoneId("Asia/Kolkata")).isEqualTo(ZoneId.of("Asia/Kolkata"));
        assertThat(MedicationScheduleEngine.resolveZoneId("Not/A_Zone")).isEqualTo(ZoneId.of("UTC"));
        assertThat(MedicationScheduleEngine.resolveZoneId("")).isEqualTo(ZoneId.of("UTC"));
    }

    @Test
    void normalizeDaysOfWeek_rejectsOutOfRangeDays() {
        assertThat(MedicationScheduleEngine.normalizeDaysOfWeek("3,1,5")).isEqualTo("1,3,5");
        assertThat(MedicationScheduleEngine.normalizeDaysOfWeek("1,2,3,4,5,6,7")).isNull();
        assertThatThrownBy(() -> MedicationScheduleEngine.normalizeDaysOfWeek("0,8"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void timeBucket_classifiesDayCorrectly() {
        assertThat(MedicationScheduleEngine.timeBucket(LocalTime.of(8, 0))).isEqualTo("Morning");
        assertThat(MedicationScheduleEngine.timeBucket(LocalTime.of(13, 30))).isEqualTo("Afternoon");
        assertThat(MedicationScheduleEngine.timeBucket(LocalTime.of(18, 45))).isEqualTo("Evening");
        assertThat(MedicationScheduleEngine.timeBucket(LocalTime.of(22, 0))).isEqualTo("Night");
    }

    @Test
    void materializeForRange_preventsDuplicateDosesAndRespectsTimezone() {
        User user = User.builder().email("a@b.com").fullName("Asha").passwordHash("x").build();
        Medication med = Medication.builder()
                .user(user)
                .name("Metformin")
                .status(MedicationStatus.ACTIVE)
                .startDate(LocalDate.of(2026, 12, 22))
                .ongoing(true)
                .timezone("Asia/Kolkata")
                .missedGraceMinutes(60)
                .build();
        med.setId(10L);

        MedicationSchedule slot = MedicationSchedule.builder()
                .medication(med)
                .timeOfDay(LocalTime.of(9, 0))
                .enabled(true)
                .build();
        slot.setId(20L);

        LocalDate day = LocalDate.of(2026, 12, 22);
        Instant now = MedicationScheduleEngine.toUtcInstant(day, LocalTime.of(8, 0), ZoneId.of("Asia/Kolkata"));

        MedicationDose savedDose = MedicationDose.builder()
                .user(user)
                .medication(med)
                .schedule(slot)
                .scheduledDate(day)
                .scheduledTime(LocalTime.of(9, 0))
                .scheduledAtUtc(MedicationScheduleEngine.toUtcInstant(day, LocalTime.of(9, 0), ZoneId.of("Asia/Kolkata")))
                .timezone("Asia/Kolkata")
                .status(DoseStatus.UPCOMING)
                .build();

        // First call: slot does not exist yet -> creates it
        when(doseRepository.findByMedicationIdAndScheduledDateAndScheduledTime(10L, day, LocalTime.of(9, 0)))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(savedDose));
        when(doseRepository.save(any(MedicationDose.class))).thenReturn(savedDose);

        List<MedicationDose> first = engine.materializeForRange(med, List.of(slot), day, day, now);
        List<MedicationDose> second = engine.materializeForRange(med, List.of(slot), day, day, now);

        assertThat(first).hasSize(1);
        assertThat(second).hasSize(1);
        assertThat(first.get(0).getStatus()).isEqualTo(DoseStatus.UPCOMING);
        assertThat(first.get(0).getTimezone()).isEqualTo("Asia/Kolkata");
        verify(doseRepository, times(1)).save(any(MedicationDose.class));
    }
}
