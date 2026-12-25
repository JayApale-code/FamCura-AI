package com.famcura.service.auth;

import com.famcura.config.AppProperties;
import com.famcura.entity.EmailVerificationOtp;
import com.famcura.entity.OtpPurpose;
import com.famcura.exception.BadRequestException;
import com.famcura.repository.EmailVerificationOtpRepository;
import com.famcura.repository.PendingRegistrationRepository;
import com.famcura.security.TokenHashUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OtpServiceTest {

    @Mock
    private EmailVerificationOtpRepository otpRepository;
    @Mock
    private PendingRegistrationRepository pendingRegistrationRepository;
    @Mock
    private EmailService emailService;

    private AppProperties appProperties;
    private OtpService otpService;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        otpService = new OtpService(otpRepository, pendingRegistrationRepository, emailService, appProperties);
    }

    @Test
    void issueAndSendOtpStoresSha256HashNotPlaintext() {
        when(otpRepository.findTopByEmailAndPurposeOrderByCreatedAtDesc("asha@example.com", OtpPurpose.REGISTRATION))
                .thenReturn(Optional.empty());
        when(otpRepository.countByEmailAndPurposeAndCreatedAtAfter(eq("asha@example.com"), eq(OtpPurpose.REGISTRATION), any()))
                .thenReturn(0L);
        when(otpRepository.countByRequestIpAndCreatedAtAfter(eq("127.0.0.1"), any()))
                .thenReturn(0L);

        otpService.issueAndSendOtp("asha@example.com", "Asha Rao", OtpPurpose.REGISTRATION, "127.0.0.1");

        ArgumentCaptor<String> rawOtpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendOtpEmail(eq("asha@example.com"), eq("Asha Rao"), rawOtpCaptor.capture(), eq(OtpPurpose.REGISTRATION), eq(5));
        String sentOtp = rawOtpCaptor.getValue();
        assertThat(sentOtp).matches("^\\d{6}$");

        ArgumentCaptor<EmailVerificationOtp> entityCaptor = ArgumentCaptor.forClass(EmailVerificationOtp.class);
        verify(otpRepository).save(entityCaptor.capture());
        assertThat(entityCaptor.getValue().getOtpHash()).isEqualTo(TokenHashUtil.sha256Hex(sentOtp));
        assertThat(entityCaptor.getValue().getOtpHash()).isNotEqualTo(sentOtp);
    }

    @Test
    void resendCooldownBlocksRapidRequests() {
        EmailVerificationOtp recent = EmailVerificationOtp.builder()
                .email("asha@example.com")
                .purpose(OtpPurpose.REGISTRATION)
                .otpHash("hash")
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        recent.setCreatedAt(Instant.now().minusSeconds(10));

        when(otpRepository.findTopByEmailAndPurposeOrderByCreatedAtDesc("asha@example.com", OtpPurpose.REGISTRATION))
                .thenReturn(Optional.of(recent));

        assertThatThrownBy(() -> otpService.issueAndSendOtp("asha@example.com", "Asha", OtpPurpose.REGISTRATION, "127.0.0.1"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Please wait");
    }

    @Test
    void verifyCorrectOtpMarksUsed() {
        EmailVerificationOtp stored = EmailVerificationOtp.builder()
                .email("asha@example.com")
                .purpose(OtpPurpose.REGISTRATION)
                .otpHash(TokenHashUtil.sha256Hex("123456"))
                .expiresAt(Instant.now().plusSeconds(120))
                .attempts(0)
                .maxAttempts(5)
                .used(false)
                .build();

        when(otpRepository.findTopByEmailAndPurposeAndUsedFalseOrderByCreatedAtDesc("asha@example.com", OtpPurpose.REGISTRATION))
                .thenReturn(Optional.of(stored));

        otpService.verifyAndConsumeOtp("asha@example.com", "123456", OtpPurpose.REGISTRATION);

        assertThat(stored.isUsed()).isTrue();
        verify(otpRepository).save(stored);
    }

    @Test
    void wrongOtpIncrementsAttemptsAndLocksAtMax() {
        EmailVerificationOtp stored = EmailVerificationOtp.builder()
                .email("asha@example.com")
                .purpose(OtpPurpose.REGISTRATION)
                .otpHash(TokenHashUtil.sha256Hex("654321"))
                .expiresAt(Instant.now().plusSeconds(120))
                .attempts(4)
                .maxAttempts(5)
                .used(false)
                .build();

        when(otpRepository.findTopByEmailAndPurposeAndUsedFalseOrderByCreatedAtDesc("asha@example.com", OtpPurpose.REGISTRATION))
                .thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> otpService.verifyAndConsumeOtp("asha@example.com", "000000", OtpPurpose.REGISTRATION))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Too many incorrect attempts");

        assertThat(stored.getAttempts()).isEqualTo(5);
        assertThat(stored.isUsed()).isTrue();
    }

    @Test
    void expiredOtpIsRejectedAndMarkedUsed() {
        EmailVerificationOtp expired = EmailVerificationOtp.builder()
                .email("asha@example.com")
                .purpose(OtpPurpose.REGISTRATION)
                .otpHash(TokenHashUtil.sha256Hex("123456"))
                .expiresAt(Instant.now().minusSeconds(5))
                .attempts(0)
                .maxAttempts(5)
                .used(false)
                .build();

        when(otpRepository.findTopByEmailAndPurposeAndUsedFalseOrderByCreatedAtDesc("asha@example.com", OtpPurpose.REGISTRATION))
                .thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> otpService.verifyAndConsumeOtp("asha@example.com", "123456", OtpPurpose.REGISTRATION))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("expired");

        assertThat(expired.isUsed()).isTrue();
    }
}
