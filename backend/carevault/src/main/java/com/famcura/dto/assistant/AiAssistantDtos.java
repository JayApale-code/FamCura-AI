package com.famcura.dto.assistant;

import com.famcura.dto.appointments.AppointmentDtos.AppointmentRequest;
import com.famcura.dto.family.FamilyMemberRequest;
import com.famcura.dto.medication.MedicationRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * DTOs for the strictly scoped AI Helping Hand module.
 * Only three write actions are permitted:
 * - family_member.create
 * - appointment.create
 * - medication.create
 */
public final class AiAssistantDtos {

    public static final String ACTION_FAMILY_CREATE = "family_member.create";
    public static final String ACTION_APPOINTMENT_CREATE = "appointment.create";
    public static final String ACTION_MEDICATION_CREATE = "medication.create";

    private AiAssistantDtos() {
    }

    public record MemberOption(
            Long id,
            String fullName,
            String relationship,
            boolean primaryMember
    ) {
    }

    public record ParseRequest(
            @NotBlank(message = "Please enter an instruction")
            @Size(max = 1500, message = "Instruction must be at most 1500 characters")
            String message,

            @Size(max = 64)
            String timezone,

            @Size(max = 60)
            String pendingAction,

            Map<String, Object> pendingFields
    ) {
    }

    public record ParseResponse(
            boolean aiUsed,
            String mode,
            String action,
            String targetModule,
            boolean readyToConfirm,
            String assistantMessage,
            Map<String, Object> fields,
            List<String> missingFields,
            List<String> uncertainFields,
            List<String> warnings,
            List<MemberOption> candidateMembers
    ) {
    }

    public record ConfirmFamilyRequest(
            @NotBlank(message = "Request ID is required for duplicate protection")
            @Size(max = 80)
            String requestId,

            @NotNull(message = "Family member details are required")
            @Valid
            FamilyMemberRequest payload
    ) {
    }

    public record ConfirmAppointmentRequest(
            @NotBlank(message = "Request ID is required for duplicate protection")
            @Size(max = 80)
            String requestId,

            @NotNull(message = "Appointment details are required")
            @Valid
            AppointmentRequest payload
    ) {
    }

    public record ConfirmMedicationRequest(
            @NotBlank(message = "Request ID is required for duplicate protection")
            @Size(max = 80)
            String requestId,

            @NotNull(message = "Medication details are required")
            @Valid
            MedicationRequest payload
    ) {
    }

    public record ExecuteActionResponse(
            String action,
            String targetModule,
            Long recordId,
            String message,
            Object data
    ) {
    }
}
