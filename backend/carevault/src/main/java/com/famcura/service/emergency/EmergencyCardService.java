package com.famcura.service.emergency;

import com.famcura.dto.emergency.EmergencyCardDtos.CardTokenSummary;
import com.famcura.dto.emergency.EmergencyCardDtos.DoctorSnippet;
import com.famcura.dto.emergency.EmergencyCardDtos.EmergencyCardDetailResponse;
import com.famcura.dto.emergency.EmergencyCardDtos.MedicationSnippet;
import com.famcura.dto.emergency.EmergencyCardDtos.PublicEmergencyCardResponse;
import com.famcura.dto.emergency.EmergencyCardDtos.UpdateEmergencyCardRequest;
import com.famcura.dto.emergency.EmergencyCardDtos.VitalSnippet;
import com.famcura.entity.BloodGroup;
import com.famcura.entity.EmergencyCard;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.HealthMetricReading;
import com.famcura.entity.HealthMetricType;
import com.famcura.entity.Medication;
import com.famcura.entity.MedicationStatus;
import com.famcura.entity.SavedDoctor;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.EmergencyCardRepository;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.HealthMetricReadingRepository;
import com.famcura.repository.MedicationRepository;
import com.famcura.repository.SavedDoctorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Manages revocable, read-only Emergency Health Cards and QR share tokens.
 *
 * Security & privacy guarantees:
 * - Public endpoint returns ONLY consented emergency summary fields.
 * - Never exposes account email, passwords, Medical Vault files, or private notes
 *   when consent toggles are turned off.
 * - Regenerating or disabling a token immediately invalidates previous QR codes.
 */
@Service
@RequiredArgsConstructor
public class EmergencyCardService {

    public static final String EMERGENCY_DISCLAIMER =
            "Read-only emergency snapshot shared by the patient or family caregiver via FamCura AI. "
                    + "Information may be incomplete; confirm allergies and active medications clinically before treatment.";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder B64_URL = Base64.getUrlEncoder().withoutPadding();

    private final EmergencyCardRepository cardRepository;
    private final FamilyMemberRepository familyMemberRepository;
    private final MedicationRepository medicationRepository;
    private final HealthMetricReadingRepository metricReadingRepository;
    private final SavedDoctorRepository savedDoctorRepository;

    @Transactional
    public List<CardTokenSummary> listOrCreateForUser(Long userId) {
        List<FamilyMember> members = familyMemberRepository
                .findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(userId);
        List<CardTokenSummary> out = new ArrayList<>();
        for (FamilyMember fm : members) {
            EmergencyCard card = getOrCreateEntity(fm);
            out.add(new CardTokenSummary(
                    fm.getId(),
                    card.getShareToken(),
                    card.isEnabled(),
                    card.getAccessCount(),
                    card.getLastAccessedAt()
            ));
        }
        return out;
    }

    @Transactional
    public EmergencyCardDetailResponse getDetail(Long userId, Long memberId) {
        FamilyMember fm = getOwnedMember(userId, memberId);
        EmergencyCard card = getOrCreateEntity(fm);
        return toDetailDto(card, buildSummary(card, fm));
    }

    @Transactional
    public EmergencyCardDetailResponse update(Long userId, Long memberId, UpdateEmergencyCardRequest req) {
        FamilyMember fm = getOwnedMember(userId, memberId);
        EmergencyCard card = getOrCreateEntity(fm);

        if (req.enabled() != null) {
            card.setEnabled(req.enabled());
            card.setRevokedAt(req.enabled() ? null : Instant.now());
        }
        if (req.includeAllergiesNotes() != null) card.setIncludeAllergiesNotes(req.includeAllergiesNotes());
        if (req.includeMedications() != null) card.setIncludeMedications(req.includeMedications());
        if (req.includeVitals() != null) card.setIncludeVitals(req.includeVitals());
        if (req.includeDoctorContact() != null) card.setIncludeDoctorContact(req.includeDoctorContact());
        card.setEmergencyContactName(clean(req.emergencyContactName()));
        card.setEmergencyContactRelation(clean(req.emergencyContactRelation()));
        card.setEmergencyContactPhone(clean(req.emergencyContactPhone()));

        EmergencyCard saved = cardRepository.save(card);
        return toDetailDto(saved, buildSummary(saved, fm));
    }

    @Transactional
    public EmergencyCardDetailResponse regenerate(Long userId, Long memberId) {
        FamilyMember fm = getOwnedMember(userId, memberId);
        EmergencyCard card = getOrCreateEntity(fm);
        card.setShareToken(generateToken());
        card.setEnabled(true);
        card.setRegeneratedAt(Instant.now());
        card.setRevokedAt(null);
        card.setAccessCount(0);
        card.setLastAccessedAt(null);
        EmergencyCard saved = cardRepository.save(card);
        return toDetailDto(saved, buildSummary(saved, fm));
    }

    @Transactional
    public EmergencyCardDetailResponse toggle(Long userId, Long memberId, boolean enabled) {
        FamilyMember fm = getOwnedMember(userId, memberId);
        EmergencyCard card = getOrCreateEntity(fm);
        card.setEnabled(enabled);
        card.setRevokedAt(enabled ? null : Instant.now());
        EmergencyCard saved = cardRepository.save(card);
        return toDetailDto(saved, buildSummary(saved, fm));
    }

    @Transactional
    public PublicEmergencyCardResponse getPublicByToken(String token) {
        if (!StringUtils.hasText(token)) {
            throw new ResourceNotFoundException("Emergency card not found or has been revoked.");
        }
        EmergencyCard card = cardRepository.findByShareTokenAndEnabledTrue(token.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Emergency card not found or has been revoked."));

        FamilyMember fm = card.getFamilyMember();
        if (fm == null || !fm.isActive()) {
            throw new ResourceNotFoundException("Emergency card not found or has been revoked.");
        }

        card.setAccessCount(card.getAccessCount() + 1);
        card.setLastAccessedAt(Instant.now());
        cardRepository.save(card);

        return buildSummary(card, fm);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private EmergencyCard getOrCreateEntity(FamilyMember fm) {
        return cardRepository.findByFamilyMemberIdAndUserId(fm.getId(), fm.getUser().getId())
                .orElseGet(() -> cardRepository.save(EmergencyCard.builder()
                        .user(fm.getUser())
                        .familyMember(fm)
                        .shareToken(generateToken())
                        .enabled(true)
                        .includeAllergiesNotes(true)
                        .includeMedications(true)
                        .includeVitals(true)
                        .includeDoctorContact(true)
                        .regeneratedAt(Instant.now())
                        .build()));
    }

    private PublicEmergencyCardResponse buildSummary(EmergencyCard card, FamilyMember fm) {
        Long userId = fm.getUser().getId();
        Integer age = fm.getDateOfBirth() != null
                ? Period.between(fm.getDateOfBirth(), LocalDate.now()).getYears()
                : null;
        String bloodLabel = fm.getBloodGroup() != null ? fm.getBloodGroup().getLabel() : BloodGroup.UNKNOWN.getLabel();

        List<MedicationSnippet> meds = List.of();
        if (card.isIncludeMedications()) {
            List<Medication> active = medicationRepository.findAllByUserIdAndStatus(userId, MedicationStatus.ACTIVE);
            meds = active.stream()
                    .filter(m -> m.getFamilyMember() != null && fm.getId().equals(m.getFamilyMember().getId()))
                    .map(m -> new MedicationSnippet(
                            m.getName(),
                            m.getDosage(),
                            m.getStrength(),
                            m.getMealInstruction() != null ? m.getMealInstruction().getLabel() : null
                    ))
                    .toList();
        }

        List<VitalSnippet> vitals = List.of();
        if (card.isIncludeVitals()) {
            List<HealthMetricReading> readings = metricReadingRepository
                    .findAllByUserIdOrderByRecordedDateDescRecordedTimeDesc(userId);
            Map<HealthMetricType, VitalSnippet> latestByType = new LinkedHashMap<>();
            for (HealthMetricReading r : readings) {
                if (r.getFamilyMember() == null || !fm.getId().equals(r.getFamilyMember().getId())) continue;
                if (latestByType.containsKey(r.getMetricType())) continue;
                String val = r.getValueSecondary() != null
                        ? strip(r.getValuePrimary()) + "/" + strip(r.getValueSecondary())
                        : strip(r.getValuePrimary());
                latestByType.put(r.getMetricType(), new VitalSnippet(
                        r.getMetricType().getLabel(),
                        val,
                        r.getUnit(),
                        r.getRecordedDate().toString()
                ));
                if (latestByType.size() >= 5) break;
            }
            vitals = new ArrayList<>(latestByType.values());
        }

        List<DoctorSnippet> doctors = List.of();
        if (card.isIncludeDoctorContact()) {
            List<SavedDoctor> savedDoctors = savedDoctorRepository.findAllByUserIdOrderByDoctorNameAsc(userId);
            doctors = savedDoctors.stream()
                    .limit(3)
                    .map(d -> new DoctorSnippet(d.getDoctorName(), d.getSpecialty(), d.getFacilityName(), d.getPhone()))
                    .toList();
        }

        return new PublicEmergencyCardResponse(
                fm.getFullName(),
                fm.getRelationship() != null ? fm.getRelationship().name() : "",
                age,
                fm.getDateOfBirth(),
                fm.getGender() != null ? fm.getGender().name() : null,
                bloodLabel,
                fm.getProfileImageUrl(),
                fm.getPhoneNumber(),
                card.isIncludeAllergiesNotes() ? fm.getNotes() : null,
                card.getEmergencyContactName(),
                card.getEmergencyContactRelation(),
                card.getEmergencyContactPhone(),
                meds,
                vitals,
                doctors,
                fm.getUpdatedAt() != null ? fm.getUpdatedAt() : card.getUpdatedAt(),
                EMERGENCY_DISCLAIMER
        );
    }

    private EmergencyCardDetailResponse toDetailDto(EmergencyCard c, PublicEmergencyCardResponse summary) {
        return new EmergencyCardDetailResponse(
                c.getId(),
                c.getFamilyMember().getId(),
                c.getShareToken(),
                c.isEnabled(),
                c.isIncludeAllergiesNotes(),
                c.isIncludeMedications(),
                c.isIncludeVitals(),
                c.isIncludeDoctorContact(),
                c.getEmergencyContactName(),
                c.getEmergencyContactRelation(),
                c.getEmergencyContactPhone(),
                c.getAccessCount(),
                c.getLastAccessedAt(),
                c.getRegeneratedAt(),
                c.getRevokedAt(),
                summary
        );
    }

    private FamilyMember getOwnedMember(Long userId, Long memberId) {
        return familyMemberRepository.findByIdAndUserIdAndActiveTrue(memberId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Family member not found"));
    }

    private String generateToken() {
        byte[] bytes = new byte[18]; // 24 URL-safe chars (144-bit entropy) — compact QR for clean small rendering!
        SECURE_RANDOM.nextBytes(bytes);
        return B64_URL.encodeToString(bytes);
    }

    private String strip(java.math.BigDecimal bd) {
        return bd == null ? "" : bd.stripTrailingZeros().toPlainString();
    }

    private String clean(String v) {
        return StringUtils.hasText(v) ? v.trim() : null;
    }
}
