package com.famcura.service.family;

import com.famcura.dto.family.FamilyMemberRequest;
import com.famcura.dto.family.FamilyMemberResponse;
import com.famcura.entity.BloodGroup;
import com.famcura.entity.FamilyMember;
import com.famcura.entity.User;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;

/**
 * Business logic for managing family member profiles.
 *
 * Security guarantee:
 * Every operation receives {@code currentUserId} from the verified JWT security context
 * and queries with both {@code id} AND {@code userId}. Accessing another user's ID
 * returns 404 Not Found—never leaking whether that record exists.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FamilyMemberService {

    private final FamilyMemberRepository familyMemberRepository;
    private final UserRepository userRepository;

    @Transactional
    public FamilyMemberResponse create(Long currentUserId, FamilyMemberRequest request) {
        User owner = userRepository.findById(currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found"));

        long existingCount = familyMemberRepository.countByUserIdAndActiveTrue(currentUserId);
        boolean shouldBePrimary = existingCount == 0 || Boolean.TRUE.equals(request.primaryMember());

        if (shouldBePrimary && existingCount > 0) {
            familyMemberRepository.clearPrimaryForUser(currentUserId, null);
        }

        FamilyMember member = FamilyMember.builder()
                .user(owner)
                .fullName(request.fullName().trim())
                .relationship(request.relationship())
                .dateOfBirth(request.dateOfBirth())
                .gender(request.gender())
                .bloodGroup(request.bloodGroup() == null ? BloodGroup.UNKNOWN : request.bloodGroup())
                .phoneNumber(trimToNull(request.phoneNumber()))
                .email(normalizeEmailOrNull(request.email()))
                .profileImageUrl(trimToNull(request.profileImageUrl()))
                .notes(trimToNull(request.notes()))
                .primaryMember(shouldBePrimary)
                .active(true)
                .build();

        FamilyMember saved = familyMemberRepository.save(member);
        log.info("Created family member id={} for userId={}", saved.getId(), currentUserId);
        return FamilyMemberResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<FamilyMemberResponse> listForUser(Long currentUserId) {
        return familyMemberRepository
                .findAllByUserIdAndActiveTrueOrderByPrimaryMemberDescFullNameAsc(currentUserId)
                .stream()
                .map(FamilyMemberResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public FamilyMemberResponse getById(Long currentUserId, Long memberId) {
        FamilyMember member = findOwnedActiveMember(currentUserId, memberId);
        return FamilyMemberResponse.from(member);
    }

    @Transactional
    public FamilyMemberResponse update(Long currentUserId, Long memberId, FamilyMemberRequest request) {
        FamilyMember member = findOwnedActiveMember(currentUserId, memberId);

        member.setFullName(request.fullName().trim());
        member.setRelationship(request.relationship());
        member.setDateOfBirth(request.dateOfBirth());
        member.setGender(request.gender());
        member.setBloodGroup(request.bloodGroup() == null ? BloodGroup.UNKNOWN : request.bloodGroup());
        member.setPhoneNumber(trimToNull(request.phoneNumber()));
        member.setEmail(normalizeEmailOrNull(request.email()));
        member.setProfileImageUrl(trimToNull(request.profileImageUrl()));
        member.setNotes(trimToNull(request.notes()));

        if (Boolean.TRUE.equals(request.primaryMember())) {
            familyMemberRepository.clearPrimaryForUser(currentUserId, member.getId());
            member.setPrimaryMember(true);
        } else if (Boolean.FALSE.equals(request.primaryMember()) && member.isPrimaryMember()) {
            member.setPrimaryMember(false);
        }

        FamilyMember saved = familyMemberRepository.save(member);
        log.info("Updated family member id={} for userId={}", saved.getId(), currentUserId);
        return FamilyMemberResponse.from(saved);
    }

    @Transactional
    public FamilyMemberResponse setPrimary(Long currentUserId, Long memberId) {
        FamilyMember member = findOwnedActiveMember(currentUserId, memberId);
        familyMemberRepository.clearPrimaryForUser(currentUserId, member.getId());
        member.setPrimaryMember(true);
        FamilyMember saved = familyMemberRepository.save(member);
        return FamilyMemberResponse.from(saved);
    }

    /**
     * Soft-deletes a family member profile so future medical documents,
     * prescriptions, metrics, medications, and appointments are never orphaned
     * or accidentally destroyed.
     */
    @Transactional
    public void delete(Long currentUserId, Long memberId) {
        FamilyMember member = findOwnedActiveMember(currentUserId, memberId);
        boolean wasPrimary = member.isPrimaryMember();

        member.setActive(false);
        member.setPrimaryMember(false);
        familyMemberRepository.save(member);

        if (wasPrimary) {
            familyMemberRepository
                    .findFirstByUserIdAndActiveTrueOrderByCreatedAtAsc(currentUserId)
                    .ifPresent(nextPrimary -> {
                        nextPrimary.setPrimaryMember(true);
                        familyMemberRepository.save(nextPrimary);
                    });
        }
        log.info("Soft-deleted family member id={} for userId={}", memberId, currentUserId);
    }

    private FamilyMember findOwnedActiveMember(Long currentUserId, Long memberId) {
        return familyMemberRepository.findByIdAndUserIdAndActiveTrue(memberId, currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Family member not found"));
    }

    private String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }

    private String normalizeEmailOrNull(String email) {
        String trimmed = trimToNull(email);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }
}
