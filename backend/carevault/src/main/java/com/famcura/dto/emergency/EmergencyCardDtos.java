package com.famcura.dto.emergency;

import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class EmergencyCardDtos {
    private EmergencyCardDtos() {}

    public record UpdateEmergencyCardRequest(
            Boolean enabled,
            Boolean includeAllergiesNotes,
            Boolean includeMedications,
            Boolean includeVitals,
            Boolean includeDoctorContact,
            @Size(max = 120) String emergencyContactName,
            @Size(max = 60) String emergencyContactRelation,
            @Size(max = 40) String emergencyContactPhone
    ) {}

    public record CardTokenSummary(
            Long familyMemberId,
            String shareToken,
            boolean enabled,
            long accessCount,
            Instant lastAccessedAt
    ) {}

    public record MedicationSnippet(
            String name,
            String dosage,
            String strength,
            String mealInstruction
    ) {}

    public record VitalSnippet(
            String label,
            String value,
            String unit,
            String recordedDate
    ) {}

    public record DoctorSnippet(
            String doctorName,
            String specialty,
            String facilityName,
            String phone
    ) {}

    public record PublicEmergencyCardResponse(
            String fullName,
            String relationship,
            Integer age,
            LocalDate dateOfBirth,
            String gender,
            String bloodGroupLabel,
            String profileImageUrl,
            String memberPhone,
            String allergyAndHealthNotes,
            String emergencyContactName,
            String emergencyContactRelation,
            String emergencyContactPhone,
            List<MedicationSnippet> activeMedications,
            List<VitalSnippet> latestVitals,
            List<DoctorSnippet> doctorContacts,
            Instant lastUpdatedAt,
            String disclaimer
    ) {}

    public record EmergencyCardDetailResponse(
            Long id,
            Long familyMemberId,
            String shareToken,
            boolean enabled,
            boolean includeAllergiesNotes,
            boolean includeMedications,
            boolean includeVitals,
            boolean includeDoctorContact,
            String emergencyContactName,
            String emergencyContactRelation,
            String emergencyContactPhone,
            long accessCount,
            Instant lastAccessedAt,
            Instant regeneratedAt,
            Instant revokedAt,
            PublicEmergencyCardResponse summary
    ) {}
}
