package com.famcura.dto.family;

import com.famcura.entity.BloodGroup;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.Gender;
import com.famcura.entity.Relationship;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;

/**
 * Safe API response representing a family member health profile.
 */
public record FamilyMemberResponse(
        Long id,
        String fullName,
        Relationship relationship,
        LocalDate dateOfBirth,
        Integer age,
        Gender gender,
        BloodGroup bloodGroup,
        String bloodGroupLabel,
        String phoneNumber,
        String email,
        String profileImageUrl,
        String notes,
        boolean primaryMember,
        Instant createdAt,
        Instant updatedAt
) {
    public static FamilyMemberResponse from(FamilyMember member) {
        BloodGroup bg = member.getBloodGroup() == null ? BloodGroup.UNKNOWN : member.getBloodGroup();
        Integer age = member.getDateOfBirth() == null
                ? null
                : Period.between(member.getDateOfBirth(), LocalDate.now()).getYears();

        return new FamilyMemberResponse(
                member.getId(),
                member.getFullName(),
                member.getRelationship(),
                member.getDateOfBirth(),
                age,
                member.getGender(),
                bg,
                bg.getLabel(),
                member.getPhoneNumber(),
                member.getEmail(),
                member.getProfileImageUrl(),
                member.getNotes(),
                member.isPrimaryMember(),
                member.getCreatedAt(),
                member.getUpdatedAt()
        );
    }
}
