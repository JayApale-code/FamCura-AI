package com.famcura.service.assistant;

import com.famcura.dto.assistant.AiAssistantDtos;
import com.famcura.dto.assistant.AiAssistantDtos.ConfirmFamilyRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ExecuteActionResponse;
import com.famcura.dto.family.FamilyMemberRequest;
import com.famcura.dto.family.FamilyMemberResponse;
import com.famcura.entity.BloodGroup;
import com.famcura.entity.Gender;
import com.famcura.entity.Relationship;
import com.famcura.service.appointments.AppointmentService;
import com.famcura.service.family.FamilyMemberService;
import com.famcura.service.medication.MedicationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiAssistantActionServiceTest {

    @Mock
    private FamilyMemberService familyMemberService;
    @Mock
    private AppointmentService appointmentService;
    @Mock
    private MedicationService medicationService;

    @InjectMocks
    private AiAssistantActionService actionService;

    @Test
    void allowlistContainsStrictlyThreeCreateActions() {
        assertThat(AiAssistantActionService.ALLOWED_WRITE_ACTIONS)
                .containsExactlyInAnyOrder(
                        AiAssistantDtos.ACTION_FAMILY_CREATE,
                        AiAssistantDtos.ACTION_APPOINTMENT_CREATE,
                        AiAssistantDtos.ACTION_MEDICATION_CREATE
                );
    }

    @Test
    void idempotencyPreventsDuplicateFamilyMemberCreationOnRetry() {
        FamilyMemberRequest payload = new FamilyMemberRequest(
                "Priya Singh", Relationship.OTHER, LocalDate.of(2000, 5, 10),
                Gender.FEMALE, BloodGroup.O_POSITIVE, null, null, null, "Sister", false
        );
        FamilyMemberResponse saved = new FamilyMemberResponse(
                99L, "Priya Singh", Relationship.OTHER, LocalDate.of(2000, 5, 10), 26,
                Gender.FEMALE, BloodGroup.O_POSITIVE, "O+", null, null, null, "Sister", false,
                Instant.now(), Instant.now()
        );
        when(familyMemberService.create(eq(5L), any())).thenReturn(saved);

        ConfirmFamilyRequest req = new ConfirmFamilyRequest("req-unique-1", payload);
        ExecuteActionResponse first = actionService.executeCreateFamilyMember(5L, req);
        ExecuteActionResponse retry = actionService.executeCreateFamilyMember(5L, req);

        assertThat(first.recordId()).isEqualTo(99L);
        assertThat(retry.recordId()).isEqualTo(99L);
        verify(familyMemberService, times(1)).create(eq(5L), any());
    }
}
