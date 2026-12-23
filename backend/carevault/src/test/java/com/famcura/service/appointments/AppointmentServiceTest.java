package com.famcura.service.appointments;

import com.famcura.config.AppProperties;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentRequest;
import com.famcura.dto.appointments.AppointmentDtos.AppointmentResponse;
import com.famcura.entity.Appointment;
import com.famcura.entity.AppointmentReminder;
import com.famcura.entity.AppointmentStatus;
import com.famcura.entity.AppointmentType;
import com.famcura.entity.User;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.repository.AppointmentReminderRepository;
import com.famcura.repository.AppointmentRepository;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.HealthMetricReadingRepository;
import com.famcura.repository.HealthSummaryRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.MedicationRepository;
import com.famcura.repository.PushSubscriptionRepository;
import com.famcura.repository.SavedDoctorRepository;
import com.famcura.repository.UserRepository;
import com.famcura.service.medication.WebPushService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppointmentServiceTest {

    @Mock private AppProperties appProperties;
    @Mock private UserRepository userRepository;
    @Mock private FamilyMemberRepository familyMemberRepository;
    @Mock private MedicalDocumentRepository medicalDocumentRepository;
    @Mock private HealthSummaryRepository healthSummaryRepository;
    @Mock private MedicationRepository medicationRepository;
    @Mock private HealthMetricReadingRepository metricReadingRepository;
    @Mock private AppointmentRepository appointmentRepository;
    @Mock private AppointmentReminderRepository reminderRepository;
    @Mock private SavedDoctorRepository savedDoctorRepository;
    @Mock private PushSubscriptionRepository pushSubscriptionRepository;
    @Mock private WebPushService webPushService;

    @InjectMocks private AppointmentService service;

    @Test
    void create_createsAppointmentAndDeduplicatedReminders() {
        User u = User.builder().fullName("Jay").email("j@x.com").passwordHash("h").build();
        u.setId(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(u));
        when(appointmentRepository.save(any(Appointment.class))).thenAnswer(inv -> {
            Appointment a = inv.getArgument(0);
            a.setId(22L);
            return a;
        });
        when(reminderRepository.findByAppointmentIdAndMinutesBefore(any(), any(Integer.class))).thenReturn(Optional.empty());
        when(reminderRepository.save(any(AppointmentReminder.class))).thenAnswer(i -> i.getArgument(0));
        when(reminderRepository.findAllByAppointmentIdOrderByMinutesBeforeDesc(22L)).thenReturn(List.of());

        AppointmentResponse resp = service.create(1L, new AppointmentRequest(
                null, "Annual Checkup", AppointmentType.CHECKUP,
                "Dr. Rao", "Internal Medicine", "City Clinic", "MG Road", "9999999999", null,
                LocalDate.of(2026, 12, 28), LocalTime.of(10, 30), "Asia/Kolkata", 30,
                "Routine review", null, null, null, null, true, List.of(1440, 60)
        ));

        assertThat(resp.status()).isEqualTo(AppointmentStatus.UPCOMING);
        assertThat(resp.notesSource()).isEqualTo("USER_ENTERED");
        verify(reminderRepository, times(2)).save(any(AppointmentReminder.class));
    }

    @Test
    void buildIcs_rejectsForeignUserAppointment() {
        when(appointmentRepository.findByIdAndUserId(999L, 1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.buildIcs(1L, 999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
