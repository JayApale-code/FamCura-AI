package com.famcura.service.emergency;

import com.famcura.dto.emergency.EmergencyCardDtos.EmergencyCardDetailResponse;
import com.famcura.dto.emergency.EmergencyCardDtos.PublicEmergencyCardResponse;
import com.famcura.dto.emergency.EmergencyCardDtos.UpdateEmergencyCardRequest;
import com.famcura.entity.BloodGroup;
import com.famcura.entity.EmergencyCard;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.HealthMetricReading;
import com.famcura.entity.HealthMetricType;
import com.famcura.entity.MealInstruction;
import com.famcura.entity.Medication;
import com.famcura.entity.MedicationStatus;
import com.famcura.entity.Relationship;
import com.famcura.entity.Role;
import com.famcura.entity.SavedDoctor;
import com.famcura.entity.User;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.EmergencyCardRepository;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.HealthMetricReadingRepository;
import com.famcura.repository.MedicationRepository;
import com.famcura.repository.SavedDoctorRepository;
import org.junit.jupiter.api.BeforeEach;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmergencyCardServiceTest {

    @Mock private EmergencyCardRepository cardRepository;
    @Mock private FamilyMemberRepository familyMemberRepository;
    @Mock private MedicationRepository medicationRepository;
    @Mock private HealthMetricReadingRepository metricReadingRepository;
    @Mock private SavedDoctorRepository savedDoctorRepository;

    @InjectMocks private EmergencyCardService service;

    private User user;
    private FamilyMember member;
    private EmergencyCard card;

    @BeforeEach
    void setUp() {
        user = User.builder()
                .fullName("Jay")
                .email("jay@example.com")
                .passwordHash("h")
                .role(Role.USER)
                .enabled(true)
                .build();
        user.setId(1L);

        member = FamilyMember.builder()
                .user(user)
                .fullName("Jay Apale")
                .relationship(Relationship.SELF)
                .bloodGroup(BloodGroup.O_POSITIVE)
                .dateOfBirth(LocalDate.of(2004, 12, 14))
                .phoneNumber("+91 9876543210")
                .notes("Penicillin allergy")
                .active(true)
                .build();
        member.setId(10L);

        card = EmergencyCard.builder()
                .user(user)
                .familyMember(member)
                .shareToken("InitialToken1234567890AB")
                .enabled(true)
                .includeAllergiesNotes(true)
                .includeMedications(true)
                .includeVitals(true)
                .includeDoctorContact(true)
                .accessCount(0)
                .regeneratedAt(Instant.now())
                .build();
        card.setId(100L);
    }

    @Test
    void getDetail_createsCardWhenMissing() {
        when(familyMemberRepository.findByIdAndUserIdAndActiveTrue(10L, 1L)).thenReturn(Optional.of(member));
        when(cardRepository.findByFamilyMemberIdAndUserId(10L, 1L)).thenReturn(Optional.empty());
        when(cardRepository.save(any(EmergencyCard.class))).thenAnswer(inv -> {
            EmergencyCard c = inv.getArgument(0);
            c.setId(101L);
            return c;
        });
        when(medicationRepository.findAllByUserIdAndStatus(1L, MedicationStatus.ACTIVE)).thenReturn(List.of());
        when(metricReadingRepository.findAllByUserIdOrderByRecordedDateDescRecordedTimeDesc(1L)).thenReturn(List.of());
        when(savedDoctorRepository.findAllByUserIdOrderByDoctorNameAsc(1L)).thenReturn(List.of());

        EmergencyCardDetailResponse detail = service.getDetail(1L, 10L);

        assertNotNull(detail.shareToken());
        assertEquals(24, detail.shareToken().length());
        assertTrue(detail.enabled());
        assertEquals("O+", detail.summary().bloodGroupLabel());
        assertEquals("Penicillin allergy", detail.summary().allergyAndHealthNotes());
    }

    @Test
    void getPublicByToken_incrementsAccessCountAndReturnsConsentedData() {
        Medication med = Medication.builder()
                .user(user)
                .familyMember(member)
                .name("Metformin")
                .dosage("1 tablet")
                .strength("500mg")
                .mealInstruction(MealInstruction.AFTER_FOOD)
                .status(MedicationStatus.ACTIVE)
                .build();
        HealthMetricReading bp = HealthMetricReading.builder()
                .user(user)
                .familyMember(member)
                .metricType(HealthMetricType.BLOOD_PRESSURE)
                .valuePrimary(new BigDecimal("120"))
                .valueSecondary(new BigDecimal("80"))
                .unit("mmHg")
                .recordedDate(LocalDate.of(2026, 12, 20))
                .recordedTime(LocalTime.of(9, 0))
                .build();
        SavedDoctor doc = SavedDoctor.builder()
                .user(user)
                .doctorName("Dr. Rao")
                .specialty("Cardiology")
                .facilityName("City Clinic")
                .phone("9999999999")
                .build();

        when(cardRepository.findByShareTokenAndEnabledTrue("InitialToken1234567890AB"))
                .thenReturn(Optional.of(card));
        when(cardRepository.save(any(EmergencyCard.class))).thenAnswer(inv -> inv.getArgument(0));
        when(medicationRepository.findAllByUserIdAndStatus(1L, MedicationStatus.ACTIVE)).thenReturn(List.of(med));
        when(metricReadingRepository.findAllByUserIdOrderByRecordedDateDescRecordedTimeDesc(1L)).thenReturn(List.of(bp));
        when(savedDoctorRepository.findAllByUserIdOrderByDoctorNameAsc(1L)).thenReturn(List.of(doc));

        PublicEmergencyCardResponse pub = service.getPublicByToken("InitialToken1234567890AB");

        assertEquals(1, card.getAccessCount());
        assertNotNull(card.getLastAccessedAt());
        assertEquals("Penicillin allergy", pub.allergyAndHealthNotes());
        assertEquals(1, pub.activeMedications().size());
        assertEquals("120/80", pub.latestVitals().get(0).value());
        assertEquals(1, pub.doctorContacts().size());
    }

    @Test
    void getPublicByToken_revokedOrMissingThrowsNotFound() {
        when(cardRepository.findByShareTokenAndEnabledTrue("revokedToken"))
                .thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.getPublicByToken("revokedToken"));
        assertThrows(ResourceNotFoundException.class, () -> service.getPublicByToken("   "));
    }

    @Test
    void regenerate_replacesTokenAndResetsAccessCount() {
        card.setAccessCount(5);
        String oldToken = card.getShareToken();
        when(familyMemberRepository.findByIdAndUserIdAndActiveTrue(10L, 1L)).thenReturn(Optional.of(member));
        when(cardRepository.findByFamilyMemberIdAndUserId(10L, 1L)).thenReturn(Optional.of(card));
        when(cardRepository.save(any(EmergencyCard.class))).thenAnswer(inv -> inv.getArgument(0));
        when(medicationRepository.findAllByUserIdAndStatus(1L, MedicationStatus.ACTIVE)).thenReturn(List.of());
        when(metricReadingRepository.findAllByUserIdOrderByRecordedDateDescRecordedTimeDesc(1L)).thenReturn(List.of());
        when(savedDoctorRepository.findAllByUserIdOrderByDoctorNameAsc(1L)).thenReturn(List.of());

        EmergencyCardDetailResponse res = service.regenerate(1L, 10L);

        assertNotEquals(oldToken, res.shareToken());
        assertEquals(0, res.accessCount());
        assertTrue(res.enabled());
        assertNull(res.revokedAt());
    }

    @Test
    void update_consentTogglesHideOptionalSections() {
        when(familyMemberRepository.findByIdAndUserIdAndActiveTrue(10L, 1L)).thenReturn(Optional.of(member));
        when(cardRepository.findByFamilyMemberIdAndUserId(10L, 1L)).thenReturn(Optional.of(card));
        when(cardRepository.save(any(EmergencyCard.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateEmergencyCardRequest req = new UpdateEmergencyCardRequest(
                true, false, false, false, false,
                "Rohan", "Brother", "+91 9000011111"
        );
        EmergencyCardDetailResponse res = service.update(1L, 10L, req);

        assertFalse(res.includeAllergiesNotes());
        assertNull(res.summary().allergyAndHealthNotes());
        assertTrue(res.summary().activeMedications().isEmpty());
        assertTrue(res.summary().latestVitals().isEmpty());
        assertTrue(res.summary().doctorContacts().isEmpty());
        assertEquals("Rohan", res.emergencyContactName());
    }
}
