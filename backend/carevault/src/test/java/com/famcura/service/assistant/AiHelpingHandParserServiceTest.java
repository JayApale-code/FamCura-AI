package com.famcura.service.assistant;

import com.famcura.config.AppProperties;
import com.famcura.dto.assistant.AiAssistantDtos;
import com.famcura.dto.assistant.AiAssistantDtos.MemberOption;
import com.famcura.dto.assistant.AiAssistantDtos.ParseRequest;
import com.famcura.dto.assistant.AiAssistantDtos.ParseResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiHelpingHandParserServiceTest {

    @Mock
    private AiAssistantActionService actionService;

    private AiHelpingHandParserService parserService;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.getGemini().setApiKey(""); // Force deterministic parser
        parserService = new AiHelpingHandParserService(props, JsonMapper.builder().build(), actionService);
    }

    @Test
    void parsesFamilyMemberWithDobAndWarnsOnDuplicate() {
        when(actionService.listAuthorizedMembers(1L)).thenReturn(List.of(
                new MemberOption(10L, "Ojas Singh", "OTHER", false)
        ));

        ParseResponse res = parserService.parse(1L, new ParseRequest(
                "Add my brother Ojas Singh, born on 12 May 2002", "Asia/Kolkata", null, null
        ));

        assertThat(res.action()).isEqualTo(AiAssistantDtos.ACTION_FAMILY_CREATE);
        assertThat(res.fields().get("fullName")).isEqualTo("Ojas Singh");
        assertThat(res.fields().get("dateOfBirth")).isEqualTo("2002-05-12");
        assertThat(res.warnings()).anyMatch(w -> w.toLowerCase().contains("already exists"));
        assertThat(res.readyToConfirm()).isTrue();
    }

    @Test
    void parsesAppointmentMatchesFatherAndAddsExternalBookingNotice() {
        when(actionService.listAuthorizedMembers(1L)).thenReturn(List.of(
                new MemberOption(21L, "Rajesh Sharma", "FATHER", false)
        ));

        ParseResponse res = parserService.parse(1L, new ParseRequest(
                "Book an appointment for my father with Dr. Sharma, cardiologist, next Monday at 11 AM",
                "Asia/Kolkata",
                null,
                null
        ));

        assertThat(res.action()).isEqualTo(AiAssistantDtos.ACTION_APPOINTMENT_CREATE);
        assertThat(res.fields().get("familyMemberId")).isEqualTo(21L);
        assertThat(res.fields().get("doctorName")).isEqualTo("Dr. Sharma");
        assertThat(res.fields().get("specialty")).isEqualTo("Cardiologist");
        assertThat(res.fields().get("appointmentTime")).isEqualTo("11:00");
        assertThat(res.fields().get("appointmentDate")).isNotNull();
        assertThat(res.warnings()).anyMatch(w -> w.toLowerCase().contains("does not book externally"));
    }

    @Test
    void retainsMultiTurnContextAcrossFollowUps() {
        when(actionService.listAuthorizedMembers(1L)).thenReturn(List.of(
                new MemberOption(30L, "Harsheeta Rao", "OTHER", false)
        ));

        ParseResponse step1 = parserService.parse(1L, new ParseRequest(
                "Add an appointment for my sister.", "Asia/Kolkata", null, null
        ));
        assertThat(step1.action()).isEqualTo(AiAssistantDtos.ACTION_APPOINTMENT_CREATE);
        assertThat(step1.readyToConfirm()).isFalse();

        ParseResponse step2 = parserService.parse(1L, new ParseRequest(
                "Harsheeta", "Asia/Kolkata", step1.action(), step1.fields()
        ));
        assertThat(step2.fields().get("familyMemberId")).isEqualTo(30L);

        ParseResponse step3 = parserService.parse(1L, new ParseRequest(
                "Dental", "Asia/Kolkata", step2.action(), step2.fields()
        ));
        assertThat(step3.fields().get("familyMemberId")).isEqualTo(30L);
        assertThat(step3.fields().get("appointmentType")).isEqualTo("DENTAL");
    }

    @Test
    void medicationDoesNotInventMissingStartDateOrScheduleTimes() {
        when(actionService.listAuthorizedMembers(1L)).thenReturn(List.of());

        ParseResponse res = parserService.parse(1L, new ParseRequest(
                "Add a medicine Paracetamol 500mg tablet for myself twice daily after food",
                "Asia/Kolkata",
                null,
                null
        ));

        assertThat(res.action()).isEqualTo(AiAssistantDtos.ACTION_MEDICATION_CREATE);
        assertThat(res.fields().get("name")).isEqualTo("Paracetamol");
        assertThat(res.fields().get("strength")).isEqualTo("500mg");
        assertThat(res.fields().get("form")).isEqualTo("TABLET");
        assertThat(res.fields().get("frequencyType")).isEqualTo("TWICE_DAILY");
        assertThat(res.fields().get("mealInstruction")).isEqualTo("AFTER_FOOD");
        assertThat(res.missingFields()).contains("startDate", "scheduleTimes");
        assertThat(res.readyToConfirm()).isFalse();
    }

    @Test
    void outOfScopeVaultRequestReturnsNullAction() {
        when(actionService.listAuthorizedMembers(1L)).thenReturn(List.of());

        ParseResponse res = parserService.parse(1L, new ParseRequest(
                "Delete my lab report from vault", "Asia/Kolkata", null, Map.of()
        ));

        assertThat(res.action()).isNull();
        assertThat(res.readyToConfirm()).isFalse();
    }
}
