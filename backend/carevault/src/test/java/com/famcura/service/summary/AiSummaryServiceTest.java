package com.famcura.service.summary;

import com.famcura.dto.summary.AiSummaryDtos.AskRecordsRequest;
import com.famcura.dto.summary.AiSummaryDtos.AskRecordsResponse;
import com.famcura.dto.summary.AiSummaryDtos.GenerateSummaryRequest;
import com.famcura.dto.summary.AiSummaryDtos.HealthSummaryResponse;
import com.famcura.entity.HealthSummary;
import com.famcura.entity.SummaryType;
import com.famcura.entity.User;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.HealthSummaryRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.MedicationDoseRepository;
import com.famcura.repository.MedicationInventoryRepository;
import com.famcura.repository.MedicationRepository;
import com.famcura.repository.UserRepository;
import com.famcura.service.vault.MedicalVaultService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiSummaryServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private FamilyMemberRepository familyMemberRepository;
    @Mock private MedicalDocumentRepository documentRepository;
    @Mock private MedicationRepository medicationRepository;
    @Mock private MedicationDoseRepository doseRepository;
    @Mock private MedicationInventoryRepository inventoryRepository;
    @Mock private HealthSummaryRepository summaryRepository;
    @Mock private MedicalVaultService medicalVaultService;
    @Mock private GeminiSummaryEnhancerService geminiEnhancer;

    private AiSummaryService service;

    @BeforeEach
    void setUp() {
        service = new AiSummaryService(
                userRepository, familyMemberRepository, documentRepository,
                medicationRepository, doseRepository, inventoryRepository,
                summaryRepository, medicalVaultService,
                new SummaryQualityValidator(), geminiEnhancer, JsonMapper.builder().build()
        );
        when(familyMemberRepository.findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(1L)).thenReturn(List.of());
        when(documentRepository.findAllByUserIdOrderByDocumentDateDescCreatedAtDesc(1L)).thenReturn(List.of());
        when(medicationRepository.findAllByUserIdOrderByNameAsc(1L)).thenReturn(List.of());
        when(doseRepository.findAllByUserIdAndScheduledDateBetweenOrderByScheduledDateAscScheduledTimeAsc(eq(1L), any(), any())).thenReturn(List.of());
    }

    @Test
    void askRecords_refusesDiagnosisRequestsSafely() {
        AskRecordsResponse resp = service.askRecords(1L, new AskRecordsRequest("ALL", "Can you diagnose what disease I have?"));
        assertThat(resp.refusedUnsafeMedicalAdvice()).isTrue();
        assertThat(resp.answer()).contains("medical diagnosis requires evaluation by a qualified healthcare professional");
    }

    @Test
    void askRecords_refusesMedicationChangesSafely() {
        AskRecordsResponse resp = service.askRecords(1L, new AskRecordsRequest("ALL", "Should I stop taking my tablet?"));
        assertThat(resp.refusedUnsafeMedicalAdvice()).isTrue();
        assertThat(resp.answer()).contains("cannot prescribe medications");
    }

    @Test
    void askRecords_handlesMissingAllergiesHonestly() {
        AskRecordsResponse resp = service.askRecords(1L, new AskRecordsRequest("ALL", "Do I have any allergies recorded?"));
        assertThat(resp.uncertainOrMissing()).isTrue();
        assertThat(resp.answer()).isEqualTo("I couldn't find any allergy information in your available records. This does not necessarily mean you have no allergies.");
    }

    @Test
    void generateSummary_persistsValidatedSnapshotWithMissingInfoFlagged() {
        User user = User.builder().fullName("Jay").email("j@x.com").passwordHash("h").build();
        user.setId(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(medicalVaultService.getLabComparisons(1L, "ALL")).thenReturn(List.of());
        when(geminiEnhancer.isConfigured()).thenReturn(false);
        when(summaryRepository.save(any(HealthSummary.class))).thenAnswer(inv -> {
            HealthSummary s = inv.getArgument(0);
            s.setId(42L);
            s.setCreatedAt(Instant.now());
            return s;
        });

        HealthSummaryResponse resp = service.generateSummary(1L, new GenerateSummaryRequest("ALL", SummaryType.COMPREHENSIVE));
        assertThat(resp.id()).isEqualTo(42L);
        assertThat(resp.generationMode()).isEqualTo("EVIDENCE_SYNTHESIS");
        assertThat(resp.validation().passed()).isTrue();
        assertThat(resp.missingInformation()).isNotEmpty();
    }
}
