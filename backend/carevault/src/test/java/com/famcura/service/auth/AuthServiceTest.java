package com.famcura.service.auth;

import com.famcura.config.AppProperties;
import com.famcura.dto.auth.ForgotPasswordRequest;
import com.famcura.dto.auth.LoginRequest;
import com.famcura.dto.auth.OtpDispatchResponse;
import com.famcura.dto.auth.RegisterRequest;
import com.famcura.dto.auth.ResetPasswordRequest;
import com.famcura.dto.auth.VerifyEmailRequest;
import com.famcura.entity.OtpPurpose;
import com.famcura.entity.PendingRegistration;
import com.famcura.entity.RefreshToken;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ConflictException;
import com.famcura.exception.UnauthorizedException;
import com.famcura.repository.PendingRegistrationRepository;
import com.famcura.repository.RefreshTokenRepository;
import com.famcura.repository.UserRepository;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.JwtService;
import com.famcura.security.TokenHashUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PendingRegistrationRepository pendingRegistrationRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private JwtService jwtService;
    @Mock
    private OtpService otpService;

    private AppProperties appProperties;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        authService = new AuthService(
                userRepository,
                pendingRegistrationRepository,
                refreshTokenRepository,
                passwordEncoder,
                authenticationManager,
                jwtService,
                otpService,
                appProperties
        );
    }

    private User buildUser(Long id, String email) {
        User user = User.builder()
                .fullName("Rohan Patel")
                .email(email)
                .passwordHash("hashed-pw")
                .role(Role.USER)
                .enabled(true)
                .emailVerified(true)
                .build();
        user.setId(id);
        return user;
    }

    @Test
    void registerCreatesPendingRegistrationAndSendsOtpWithoutActivatingUser() {
        RegisterRequest req = new RegisterRequest(
                "  Rohan Patel  ", "  Rohan@Example.COM ", "StrongPass1", "StrongPass1", "9876543210", true
        );
        when(userRepository.existsByEmail("rohan@example.com")).thenReturn(false);
        when(pendingRegistrationRepository.findByEmail("rohan@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("StrongPass1")).thenReturn("$2a$10$encoded");
        when(otpService.getExpirySeconds()).thenReturn(300);
        when(otpService.getResendCooldownSeconds()).thenReturn(60);

        OtpDispatchResponse res = authService.register(req, "127.0.0.1");

        assertThat(res.email()).isEqualTo("rohan@example.com");
        assertThat(res.expiresInSeconds()).isEqualTo(300);
        verify(pendingRegistrationRepository).save(any(PendingRegistration.class));
        verify(userRepository, never()).save(any(User.class));
        verify(otpService).issueAndSendOtp("rohan@example.com", "Rohan Patel", OtpPurpose.REGISTRATION, "127.0.0.1");
    }

    @Test
    void registerMismatchedPasswordsThrowsBadRequest() {
        RegisterRequest req = new RegisterRequest(
                "Rohan", "rohan@example.com", "StrongPass1", "Different2", null, true
        );
        assertThatThrownBy(() -> authService.register(req, "127.0.0.1"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("match");
    }

    @Test
    void registerDuplicateEmailThrowsConflict() {
        when(userRepository.existsByEmail("dup@example.com")).thenReturn(true);
        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Dup User", "dup@example.com", "StrongPass1", "StrongPass1", null, true),
                "127.0.0.1"
        )).isInstanceOf(ConflictException.class);
    }

    @Test
    void verifyEmailActivatesUserDeletesPendingAndIssuesCookieSession() {
        PendingRegistration pending = PendingRegistration.builder()
                .fullName("Rohan Patel")
                .email("rohan@example.com")
                .passwordHash("$2a$10$encoded")
                .termsAcceptedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        User saved = buildUser(10L, "rohan@example.com");

        when(userRepository.existsByEmail("rohan@example.com")).thenReturn(false);
        when(pendingRegistrationRepository.findByEmail("rohan@example.com")).thenReturn(Optional.of(pending));
        when(userRepository.save(any(User.class))).thenReturn(saved);
        when(jwtService.generateAccessToken(any(CustomUserDetails.class))).thenReturn("access.jwt");
        when(jwtService.getAccessTokenExpirationSeconds()).thenReturn(900L);

        AuthService.AuthSessionResult result = authService.verifyEmail(
                new VerifyEmailRequest("rohan@example.com", "123456", true), "JUnit"
        );

        assertThat(result.response().accessToken()).isEqualTo("access.jwt");
        assertThat(result.response().refreshToken()).isNull(); // delivered via HttpOnly cookie only
        assertThat(result.rememberMe()).isTrue();
        assertThat(result.rawRefreshToken()).isNotBlank();
        assertThat(result.cookieMaxAgeSeconds()).isGreaterThan(Duration.ofDays(29).getSeconds());
        verify(otpService).verifyAndConsumeOtp("rohan@example.com", "123456", OtpPurpose.REGISTRATION);
        verify(pendingRegistrationRepository).delete(pending);
    }

    @Test
    void loginWithBadCredentialsThrowsUnauthorized() {
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("bad"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("rohan@example.com", "wrong", false), "JUnit"))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("Invalid email or password");
    }

    @Test
    void refreshPreservesAbsoluteExpiryAndUpdatesLastActivity() {
        User user = buildUser(1L, "rohan@example.com");
        String oldRaw = "old-refresh-token";
        Instant absoluteExpiry = Instant.now().plus(Duration.ofDays(10));
        RefreshToken existing = RefreshToken.builder()
                .tokenHash(TokenHashUtil.sha256Hex(oldRaw))
                .user(user)
                .rememberMe(true)
                .sessionExpiresAt(absoluteExpiry)
                .expiresAt(absoluteExpiry)
                .lastActivityAt(Instant.now().minus(Duration.ofDays(2)))
                .revoked(false)
                .build();

        when(refreshTokenRepository.findByTokenHash(TokenHashUtil.sha256Hex(oldRaw)))
                .thenReturn(Optional.of(existing));
        when(jwtService.generateAccessToken(any(CustomUserDetails.class))).thenReturn("new.access.jwt");
        when(jwtService.getAccessTokenExpirationSeconds()).thenReturn(900L);

        AuthService.AuthSessionResult result = authService.refresh(oldRaw, "JUnit");

        assertThat(existing.isRevoked()).isTrue();
        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        RefreshToken replacement = captor.getAllValues().get(1);
        assertThat(replacement.getSessionExpiresAt()).isEqualTo(absoluteExpiry);
        assertThat(replacement.isRememberMe()).isTrue();
        assertThat(result.response().accessToken()).isEqualTo("new.access.jwt");
    }

    @Test
    void refreshRejectsInactiveSessionOver14Days() {
        User user = buildUser(1L, "rohan@example.com");
        String raw = "stale-token";
        RefreshToken inactive = RefreshToken.builder()
                .tokenHash(TokenHashUtil.sha256Hex(raw))
                .user(user)
                .rememberMe(true)
                .sessionExpiresAt(Instant.now().plus(Duration.ofDays(15)))
                .expiresAt(Instant.now().plus(Duration.ofDays(15)))
                .lastActivityAt(Instant.now().minus(Duration.ofDays(15)))
                .revoked(false)
                .build();

        when(refreshTokenRepository.findByTokenHash(TokenHashUtil.sha256Hex(raw)))
                .thenReturn(Optional.of(inactive));

        assertThatThrownBy(() -> authService.refresh(raw, "JUnit"))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("inactivity");
        assertThat(inactive.isRevoked()).isTrue();
    }

    @Test
    void refreshReuseOfRevokedTokenRevokesAllSessions() {
        User user = buildUser(1L, "rohan@example.com");
        String stolenRaw = "already-revoked-token";
        RefreshToken revoked = RefreshToken.builder()
                .tokenHash(TokenHashUtil.sha256Hex(stolenRaw))
                .user(user)
                .expiresAt(Instant.now().plusSeconds(3600))
                .revoked(true)
                .build();

        when(refreshTokenRepository.findByTokenHash(TokenHashUtil.sha256Hex(stolenRaw)))
                .thenReturn(Optional.of(revoked));
        when(refreshTokenRepository.revokeAllActiveByUser(user)).thenReturn(2);

        assertThatThrownBy(() -> authService.refresh(stolenRaw, "JUnit"))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("revoked");
        verify(refreshTokenRepository).revokeAllActiveByUser(user);
    }

    @Test
    void forgotPasswordDoesNotRevealMissingEmail() {
        when(userRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());
        when(otpService.getExpirySeconds()).thenReturn(300);
        when(otpService.getResendCooldownSeconds()).thenReturn(60);

        OtpDispatchResponse res = authService.forgotPassword(new ForgotPasswordRequest("unknown@example.com"), "127.0.0.1");

        assertThat(res.email()).isEqualTo("unknown@example.com");
        verify(otpService, never()).issueAndSendOtp(any(), any(), any(), any());
    }

    @Test
    void resetPasswordUpdatesHashAndRevokesAllActiveSessions() {
        User user = buildUser(5L, "rohan@example.com");
        when(userRepository.findByEmail("rohan@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("NewStrongPass1")).thenReturn("$2a$10$newHash");

        authService.resetPassword(new ResetPasswordRequest("rohan@example.com", "123456", "NewStrongPass1", "NewStrongPass1"));

        verify(otpService).verifyAndConsumeOtp("rohan@example.com", "123456", OtpPurpose.PASSWORD_RESET);
        assertThat(user.getPasswordHash()).isEqualTo("$2a$10$newHash");
        verify(refreshTokenRepository).revokeAllActiveByUser(user);
    }
}
