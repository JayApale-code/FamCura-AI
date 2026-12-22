package com.famcura.service.medication;

import com.famcura.dto.medication.MedicationDoseResponse.RecordDoseRequest;
import com.famcura.dto.medication.MedicationOverviewDtos.SafetyCenterResponse;
import com.famcura.dto.medication.MedicationRequest;
import com.famcura.dto.medication.MedicationResponse;
import com.famcura.entity.DoseStatus;
import com.famcura.entity.InventoryUnit;
import com.famcura.entity.MealInstruction;
import com.famcura.entity.Medication;
import com.famcura.entity.MedicationDose;
import com.famcura.entity.MedicationForm;
import com.famcura.entity.MedicationFrequency;
import com.famcura.entity.MedicationInventory;
import com.famcura.entity.MedicationRefill;
import com.famcura.entity.MedicationSchedule;
import com.famcura.entity.MedicationStatus;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.MedicationDoseRepository;
import com.famcura.repository.MedicationInventoryRepository;
import com.famcura.repository.MedicationRefillRepository;
import com.famcura.repository.MedicationReminderPreferenceRepository;
import com.famcura.repository.MedicationRepository;
import com.famcura.repository.MedicationScheduleRepository;
import com.famcura.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MedicationServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private FamilyMemberRepository familyMemberRepository;
    @Mock private MedicalDocumentRepository medicalDocumentRepository;
    @Mock private MedicationRepository medicationRepository;
    @Mock private MedicationScheduleRepository scheduleRepository;
    @Mock private MedicationDoseRepository doseRepository;
    @Mock private MedicationInventoryRepository inventoryRepository;
    @Mock private MedicationRefillRepository refillRepository;
    @Mock private MedicationReminderPreferenceRepository preferenceRepository;
    @Mock private MedicationScheduleEngine scheduleEngine;
    @Mock private MedicationReminderService reminderService;
    @Mock private GeminiMedicationAssistantService aiAssistantService;

    @InjectMocks
    private MedicationService medicationService;

    private Medication buildMed(Long id, User user, BigDecimal unitsPerDose) {
        Medication med = Medication.builder()
                .user(user)
                .name("Vitamin D3")
                .dosage("1 capsule")
                .form(MedicationForm.CAPSULE)
                .status(MedicationStatus.ACTIVE)
                .frequencyType(MedicationFrequency.ONCE_DAILY)
                .mealInstruction(MealInstruction.AFTER_FOOD)
                .startDate(LocalDate.now())
                .ongoing(true)
                .timezone("UTC")
                .unitsPerDose(unitsPerDose)
                .build();
        med.setId(id);
        return med;
    }

    @Test
    void create_rejectsEndDateBeforeStartDate() {
        MedicationRequest bad = new MedicationRequest(
                null, "TestMed", null, null, null, "1 tab", null, MedicationForm.TABLET,
                null, null, null, null, null, null,
                MedicationFrequency.ONCE_DAILY, MealInstruction.AFTER_FOOD,
                LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 20), false, "UTC",
                BigDecimal.ONE, null, null, null, true, true, 15, 60,
                List.of(new MedicationRequest.ScheduleSlotRequest(LocalTime.of(8, 0), null, "Morning", null, true)),
                null
        );

        assertThatThrownBy(() -> medicationService.create(1L, bad))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("End date cannot be earlier");
    }

    @Test
    void recordDose_takenDeductsConfiguredStockAndLogsRefill() {
        User user = User.builder().email("u@x.com").fullName("Jay").passwordHash("h").build();
        user.setId(1L);
        Medication med = buildMed(5L, user, new BigDecimal("1"));
        MedicationDose dose = MedicationDose.builder()
                .user(user).medication(med).scheduledDate(LocalDate.now()).scheduledTime(LocalTime.of(9, 0))
                .scheduledAtUtc(Instant.now()).timezone("UTC").status(DoseStatus.DUE).build();
        dose.setId(99L);
        MedicationInventory inv = MedicationInventory.builder()
                .medication(med).stockTrackingEnabled(true)
                .initialQuantity(new BigDecimal("20")).currentQuantity(new BigDecimal("20"))
                .unit(InventoryUnit.CAPSULES).lowStockThreshold(new BigDecimal("5")).build();

        when(doseRepository.findByIdAndUserId(99L, 1L)).thenReturn(Optional.of(dose));
        when(inventoryRepository.findByMedicationId(5L)).thenReturn(Optional.of(inv));
        when(doseRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        var resp = medicationService.recordDose(1L, 99L, new RecordDoseRequest(DoseStatus.TAKEN, null, "Took with water", null, null));

        assertThat(resp.status()).isEqualTo(DoseStatus.TAKEN);
        assertThat(resp.inventoryDeducted()).isTrue();
        assertThat(inv.getCurrentQuantity()).isEqualByComparingTo("19");
        verify(refillRepository).save(any(MedicationRefill.class));
        verify(reminderService).acknowledgeRemindersForDose(any(), any());
    }

    @Test
    void recordDose_preventsNegativeInventory() {
        User user = User.builder().email("u@x.com").fullName("Jay").passwordHash("h").build();
        user.setId(1L);
        Medication med = buildMed(5L, user, new BigDecimal("2"));
        MedicationDose dose = MedicationDose.builder()
                .user(user).medication(med).scheduledDate(LocalDate.now()).scheduledTime(LocalTime.of(9, 0))
                .scheduledAtUtc(Instant.now()).timezone("UTC").status(DoseStatus.DUE).build();
        dose.setId(100L);
        MedicationInventory inv = MedicationInventory.builder()
                .medication(med).stockTrackingEnabled(true)
                .currentQuantity(new BigDecimal("1")).unit(InventoryUnit.CAPSULES).build();

        when(doseRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(dose));
        when(inventoryRepository.findByMedicationId(5L)).thenReturn(Optional.of(inv));

        assertThatThrownBy(() -> medicationService.recordDose(1L, 100L, new RecordDoseRequest(DoseStatus.TAKEN, null, null, null, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Insufficient stock");
        assertThat(inv.getCurrentQuantity()).isEqualByComparingTo("1");
    }

    @Test
    void recordDose_skippedDoesNotDeductStock() {
        User user = User.builder().email("u@x.com").fullName("Jay").passwordHash("h").build();
        user.setId(1L);
        Medication med = buildMed(5L, user, BigDecimal.ONE);
        MedicationDose dose = MedicationDose.builder()
                .user(user).medication(med).scheduledDate(LocalDate.now()).scheduledTime(LocalTime.of(9, 0))
                .scheduledAtUtc(Instant.now()).timezone("UTC").status(DoseStatus.DUE).build();
        dose.setId(101L);

        when(doseRepository.findByIdAndUserId(101L, 1L)).thenReturn(Optional.of(dose));
        when(doseRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        var resp = medicationService.recordDose(1L, 101L, new RecordDoseRequest(DoseStatus.SKIPPED, "Away from home", null, null, null));

        assertThat(resp.status()).isEqualTo(DoseStatus.SKIPPED);
        assertThat(resp.skipReason()).isEqualTo("Away from home");
        assertThat(resp.inventoryDeducted()).isFalse();
        verify(inventoryRepository, never()).save(any());
    }

    @Test
    void changeStatus_archivePreservesDoseHistoryAndCancelsFutureReminders() {
        User user = User.builder().email("u@x.com").fullName("Jay").passwordHash("h").build();
        user.setId(1L);
        Medication med = buildMed(7L, user, null);
        when(medicationRepository.findByIdAndUserId(7L, 1L)).thenReturn(Optional.of(med));
        when(medicationRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(scheduleRepository.findAllByMedicationIdOrderByTimeOfDayAsc(7L)).thenReturn(List.of());
        when(inventoryRepository.findByMedicationId(7L)).thenReturn(Optional.empty());

        MedicationResponse resp = medicationService.changeStatus(1L, 7L, MedicationStatus.ARCHIVED);

        assertThat(resp.status()).isEqualTo(MedicationStatus.ARCHIVED);
        assertThat(resp.archivedAt()).isNotNull();
        verify(reminderService).cancelFutureRemindersForMedication(7L);
        verify(doseRepository, never()).delete(any(MedicationDose.class));
    }

    @Test
    void getDetailed_rejectsForeignUserMedication() {
        when(medicationRepository.findDetailedByIdAndUserId(999L, 1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> medicationService.getDetailed(1L, 999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void safetyCenter_flagsOverlapsWithoutClaimingInteraction() {
        User user = User.builder().email("u@x.com").fullName("Jay").passwordHash("h").build();
        user.setId(1L);
        Medication m1 = buildMed(1L, user, null);
        m1.setName("Med A");
        Medication m2 = buildMed(2L, user, null);
        m2.setName("Med B");
        MedicationSchedule s1 = MedicationSchedule.builder().medication(m1).timeOfDay(LocalTime.of(8, 0)).enabled(true).build();
        MedicationSchedule s2 = MedicationSchedule.builder().medication(m2).timeOfDay(LocalTime.of(8, 0)).enabled(true).build();

        when(preferenceRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(medicationRepository.findAllByUserIdAndStatus(1L, MedicationStatus.ACTIVE)).thenReturn(List.of(m1, m2));
        when(scheduleRepository.findAllByMedicationIdInOrderByTimeOfDayAsc(List.of(1L, 2L))).thenReturn(List.of(s1, s2));
        when(inventoryRepository.findAllByMedicationIdIn(List.of(1L, 2L))).thenReturn(List.of());
        when(familyMemberRepository.findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(1L)).thenReturn(List.of());

        SafetyCenterResponse report = medicationService.getSafetyCenter(1L);

        assertThat(report.scheduleOverlaps()).hasSize(1);
        assertThat(report.scheduleOverlaps().get(0).note()).contains("does NOT automatically mean a drug interaction");
    }
}
