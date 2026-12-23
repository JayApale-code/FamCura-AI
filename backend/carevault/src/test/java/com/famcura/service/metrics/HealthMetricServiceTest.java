package com.famcura.service.metrics;

import com.famcura.dto.metrics.HealthMetricDtos.MetricReadingRequest;
import com.famcura.dto.metrics.HealthMetricDtos.MetricReadingResponse;
import com.famcura.entity.HealthMetricReading;
import com.famcura.entity.HealthMetricType;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.repository.FamilyMemberRepository;
import com.famcura.repository.HealthMetricReadingRepository;
import com.famcura.repository.HealthMetricReminderRepository;
import com.famcura.repository.MedicalDocumentRepository;
import com.famcura.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HealthMetricServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private FamilyMemberRepository familyMemberRepository;
    @Mock private MedicalDocumentRepository medicalDocumentRepository;
    @Mock private HealthMetricReadingRepository readingRepository;
    @Mock private HealthMetricReminderRepository reminderRepository;

    @InjectMocks private HealthMetricService service;

    @Test
    void create_rejectsInvalidBloodPressure() {
        MetricReadingRequest bad = new MetricReadingRequest(
                null, HealthMetricType.BLOOD_PRESSURE, null,
                new BigDecimal("110"), new BigDecimal("120"), null, null,
                "mmHg", LocalDate.now(), LocalTime.of(8, 0), "UTC", "Resting", null, null, null
        );
        assertThatThrownBy(() -> service.create(1L, bad))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("diastolic < systolic");
    }

    @Test
    void create_rejectsImpossibleSpo2() {
        MetricReadingRequest bad = new MetricReadingRequest(
                null, HealthMetricType.SPO2, null,
                new BigDecimal("120"), null, null, null,
                "%", LocalDate.now(), LocalTime.of(8, 0), "UTC", "Resting", null, null, null
        );
        assertThatThrownBy(() -> service.create(1L, bad))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("50% and 100%");
    }

    @Test
    void create_savesValidBloodPressureAndFlagsHigh() {
        User u = User.builder().fullName("Jay").email("j@x.com").passwordHash("h").build();
        u.setId(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(u));
        when(readingRepository.save(any(HealthMetricReading.class))).thenAnswer(inv -> {
            HealthMetricReading r = inv.getArgument(0);
            r.setId(10L);
            return r;
        });

        MetricReadingResponse resp = service.create(1L, new MetricReadingRequest(
                null, HealthMetricType.BLOOD_PRESSURE, null,
                new BigDecimal("145"), new BigDecimal("92"), 78, "Sitting",
                "mmHg", LocalDate.now(), LocalTime.of(8, 30), "Asia/Kolkata", "Resting", null, null, "Morning check"
        ));

        assertThat(resp.displayValue()).isEqualTo("145/92");
        assertThat(resp.flagLevel()).isEqualTo("HIGH");
        assertThat(resp.sourceLabel()).isEqualTo("Manually entered");
    }
}
