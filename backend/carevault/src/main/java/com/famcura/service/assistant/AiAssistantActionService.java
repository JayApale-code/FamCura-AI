package com.famcura.service.assistant;

import com.famcura.dto.appointments.AppointmentDtos.AppointmentResponse;
import com.famcura.dto.assistant.AiAssistantDtos;
import com.famcura.dto.assistant.AiAssistantDtos.ConfirmAppointmentRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ConfirmFamilyRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ConfirmMedicationRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ExecuteActionResponse;
import com.famcura.dto.assistant.AiAssistantDtos.MemberOption;
import com.famcura.dto.family.FamilyMemberResponse;
import com.famcura.dto.medication.MedicationResponse;
import com.famcura.service.appointments.AppointmentService;
import com.famcura.service.family.FamilyMemberService;
import com.famcura.service.medication.MedicationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Restricted action registry for AI Helping Hand.
 *
 * Strictly permits ONLY:
 * - family_member.create
 * - appointment.create
 * - medication.create
 * Plus read-only lookup of the authenticated user's active family members.
 *
 * Every write delegates to the existing domain service so all validation,
 * ownership checks, reminder scheduling, and inventory setup are reused.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAssistantActionService {

    public static final Set<String> ALLOWED_WRITE_ACTIONS = Set.of(
            AiAssistantDtos.ACTION_FAMILY_CREATE,
            AiAssistantDtos.ACTION_APPOINTMENT_CREATE,
            AiAssistantDtos.ACTION_MEDICATION_CREATE
    );

    private static final Duration IDEMPOTENCY_TTL = Duration.ofMinutes(15);

    private final FamilyMemberService familyMemberService;
    private final AppointmentService appointmentService;
    private final MedicationService medicationService;

    private record CachedResult(ExecuteActionResponse response, Instant expiresAt) {
    }

    private final ConcurrentHashMap<String, CachedResult> idempotencyStore = new ConcurrentHashMap<>();

    public List<MemberOption> listAuthorizedMembers(Long userId) {
        return familyMemberService.listForUser(userId).stream()
                .map(m -> new MemberOption(
                        m.id(),
                        m.fullName(),
                        m.relationship() == null ? "OTHER" : m.relationship().name(),
                        m.primaryMember()
                ))
                .toList();
    }

    public ExecuteActionResponse executeCreateFamilyMember(Long userId, ConfirmFamilyRequest request) {
        String key = idempotencyKey(userId, AiAssistantDtos.ACTION_FAMILY_CREATE, request.requestId());
        ExecuteActionResponse existing = lookupIdempotent(key);
        if (existing != null) {
            return existing;
        }

        FamilyMemberResponse created = familyMemberService.create(userId, request.payload());
        ExecuteActionResponse response = new ExecuteActionResponse(
                AiAssistantDtos.ACTION_FAMILY_CREATE,
                "Family Management",
                created.id(),
                "Added " + created.fullName() + " to your family circle.",
                created
        );
        storeIdempotent(key, response);
        log.info("AI Helping Hand executed {} for userId={} recordId={}",
                AiAssistantDtos.ACTION_FAMILY_CREATE, userId, created.id());
        return response;
    }

    public ExecuteActionResponse executeCreateAppointment(Long userId, ConfirmAppointmentRequest request) {
        String key = idempotencyKey(userId, AiAssistantDtos.ACTION_APPOINTMENT_CREATE, request.requestId());
        ExecuteActionResponse existing = lookupIdempotent(key);
        if (existing != null) {
            return existing;
        }

        AppointmentResponse created = appointmentService.create(userId, request.payload());
        ExecuteActionResponse response = new ExecuteActionResponse(
                AiAssistantDtos.ACTION_APPOINTMENT_CREATE,
                "Appointments",
                created.id(),
                "Saved appointment \"" + created.title() + "\" inside FamCura (reminders configured if enabled).",
                created
        );
        storeIdempotent(key, response);
        log.info("AI Helping Hand executed {} for userId={} recordId={}",
                AiAssistantDtos.ACTION_APPOINTMENT_CREATE, userId, created.id());
        return response;
    }

    public ExecuteActionResponse executeCreateMedication(Long userId, ConfirmMedicationRequest request) {
        String key = idempotencyKey(userId, AiAssistantDtos.ACTION_MEDICATION_CREATE, request.requestId());
        ExecuteActionResponse existing = lookupIdempotent(key);
        if (existing != null) {
            return existing;
        }

        MedicationResponse created = medicationService.create(userId, request.payload());
        ExecuteActionResponse response = new ExecuteActionResponse(
                AiAssistantDtos.ACTION_MEDICATION_CREATE,
                "Medications",
                created.id(),
                "Added medication \"" + created.name() + "\" with its schedule and reminders configured.",
                created
        );
        storeIdempotent(key, response);
        log.info("AI Helping Hand executed {} for userId={} recordId={}",
                AiAssistantDtos.ACTION_MEDICATION_CREATE, userId, created.id());
        return response;
    }

    private String idempotencyKey(Long userId, String action, String requestId) {
        return userId + ":" + action + ":" + requestId.trim();
    }

    private ExecuteActionResponse lookupIdempotent(String key) {
        CachedResult cached = idempotencyStore.get(key);
        if (cached == null) {
            return null;
        }
        if (cached.expiresAt().isBefore(Instant.now())) {
            idempotencyStore.remove(key);
            return null;
        }
        return cached.response();
    }

    private void storeIdempotent(String key, ExecuteActionResponse response) {
        Instant now = Instant.now();
        if (idempotencyStore.size() > 500) {
            idempotencyStore.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));
        }
        idempotencyStore.put(key, new CachedResult(response, now.plus(IDEMPOTENCY_TTL)));
    }
}
