package com.famcura.service.auth;

import com.famcura.config.AppProperties;
import com.famcura.dto.auth.AuthResponse;
import com.famcura.dto.auth.ForgotPasswordRequest;
import com.famcura.dto.auth.LoginRequest;
import com.famcura.dto.auth.OtpDispatchResponse;
import com.famcura.dto.auth.RegisterRequest;
import com.famcura.dto.auth.ResendOtpRequest;
import com.famcura.dto.auth.ResetPasswordRequest;
import com.famcura.dto.auth.UserSummaryDto;
import com.famcura.dto.auth.VerifyEmailRequest;
import com.famcura.entity.OtpPurpose;
import com.famcura.entity.PendingRegistration;
import com.famcura.entity.RefreshToken;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.exception.BadRequestException;
import com.famcura.exception.ConflictException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.exception.UnauthorizedException;
import com.famcura.repository.PendingRegistrationRepository;
import com.famcura.repository.RefreshTokenRepository;
import com.famcura.repository.UserRepository;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.JwtService;
import com.famcura.security.TokenHashUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

/**
 * Handles registration with mandatory email OTP verification, login with
 * Remember Me session policies, rotating refresh tokens, logout, and
 * OTP-based password reset.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PendingRegistrationRepository pendingRegistrationRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final OtpService otpService;
    private final AppProperties appProperties;

    /**
     * Carries the safe JSON response alongside the raw refresh token intended
     * exclusively for the HttpOnly cookie set by {@link com.famcura.controller.AuthController}.
     */
    public record AuthSessionResult(
            AuthResponse response,
            String rawRefreshToken,
            boolean rememberMe,
            long cookieMaxAgeSeconds
    ) {
    }

    @Transactional
    public OtpDispatchResponse register(RegisterRequest request, String clientIp) {
        String normalizedEmail = normalizeEmail(request.email());

        if (!request.password().equals(request.confirmPassword())) {
            throw new BadRequestException("Password and confirmation password do not match");
        }
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ConflictException("An account with this email address already exists");
        }

        AppProperties.Otp otpCfg = appProperties.getAuth().getOtp();
        Instant now = Instant.now();
        Instant pendingExpiry = now.plus(Duration.ofHours(otpCfg.getPendingRegistrationHours()));

        PendingRegistration pending = pendingRegistrationRepository.findByEmail(normalizedEmail)
                .orElseGet(PendingRegistration::new);
        pending.setFullName(request.fullName().trim());
        pending.setEmail(normalizedEmail);
        pending.setPasswordHash(passwordEncoder.encode(request.password()));
        pending.setPhoneNumber(StringUtils.hasText(request.phoneNumber()) ? request.phoneNumber().trim() : null);
        pending.setTermsAcceptedAt(now);
        pending.setExpiresAt(pendingExpiry);
        pendingRegistrationRepository.save(pending);

        otpService.issueAndSendOtp(normalizedEmail, pending.getFullName(), OtpPurpose.REGISTRATION, clientIp);
        log.info("Initiated pending registration and sent verification OTP");

        return new OtpDispatchResponse(
                normalizedEmail,
                otpService.getExpirySeconds(),
                otpService.getResendCooldownSeconds()
        );
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public AuthSessionResult verifyEmail(VerifyEmailRequest request, String userAgent) {
        String normalizedEmail = normalizeEmail(request.email());

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ConflictException("This email address is already verified. Please sign in.");
        }

        PendingRegistration pending = pendingRegistrationRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new BadRequestException("No pending registration found for this email. Please sign up again."));

        if (pending.getExpiresAt().isBefore(Instant.now())) {
            pendingRegistrationRepository.delete(pending);
            throw new BadRequestException("Your registration request has expired. Please sign up again.");
        }

        otpService.verifyAndConsumeOtp(normalizedEmail, request.otp(), OtpPurpose.REGISTRATION);

        User user = User.builder()
                .fullName(pending.getFullName())
                .email(pending.getEmail())
                .passwordHash(pending.getPasswordHash())
                .phoneNumber(pending.getPhoneNumber())
                .role(Role.USER)
                .enabled(true)
                .emailVerified(true)
                .build();

        User savedUser = userRepository.save(user);
        pendingRegistrationRepository.delete(pending);
        log.info("Verified email and activated new user account id={}", savedUser.getId());

        return issueSession(savedUser, request.isRememberMe(), null, userAgent);
    }

    @Transactional
    public OtpDispatchResponse resendOtp(ResendOtpRequest request, String clientIp) {
        String normalizedEmail = normalizeEmail(request.email());
        OtpPurpose purpose = request.resolvedPurpose();

        if (purpose == OtpPurpose.REGISTRATION) {
            Optional<PendingRegistration> pending = pendingRegistrationRepository.findByEmail(normalizedEmail);
            if (pending.isPresent() && pending.get().getExpiresAt().isAfter(Instant.now())
                    && !userRepository.existsByEmail(normalizedEmail)) {
                otpService.issueAndSendOtp(normalizedEmail, pending.get().getFullName(), OtpPurpose.REGISTRATION, clientIp);
            }
        } else {
            Optional<User> user = userRepository.findByEmail(normalizedEmail);
            if (user.isPresent() && user.get().isEnabled()) {
                otpService.issueAndSendOtp(normalizedEmail, user.get().getFullName(), OtpPurpose.PASSWORD_RESET, clientIp);
            }
        }

        // Neutral response prevents email enumeration.
        return new OtpDispatchResponse(
                normalizedEmail,
                otpService.getExpirySeconds(),
                otpService.getResendCooldownSeconds()
        );
    }

    @Transactional
    public AuthSessionResult login(LoginRequest request, String userAgent) {
        String normalizedEmail = normalizeEmail(request.email());
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(normalizedEmail, request.password())
            );
        } catch (BadCredentialsException ex) {
            throw new UnauthorizedException("Invalid email or password");
        } catch (DisabledException ex) {
            throw new UnauthorizedException("This account is disabled. Please contact support.");
        }

        CustomUserDetails principal = (CustomUserDetails) authentication.getPrincipal();
        User user = userRepository.findById(principal.getId())
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        return issueSession(user, request.isRememberMe(), null, userAgent);
    }

    /**
     * Rotates a valid refresh token while strictly enforcing:
     * 1. Reuse detection (revoked token -> revoke all active sessions for user).
     * 2. Absolute maximum session lifetime (never extended on refresh).
     * 3. Inactivity timeout (14 days without meaningful authenticated activity).
     */
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public AuthSessionResult refresh(String rawRefreshToken, String userAgent) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            throw new UnauthorizedException("Refresh session missing. Please sign in again.");
        }

        String presentedHash = TokenHashUtil.sha256Hex(rawRefreshToken.trim());
        RefreshToken storedToken = refreshTokenRepository.findByTokenHash(presentedHash)
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh session. Please sign in again."));

        User user = storedToken.getUser();
        Instant now = Instant.now();

        if (storedToken.isRevoked()) {
            int revokedCount = refreshTokenRepository.revokeAllActiveByUser(user);
            log.warn("Refresh token reuse detected for userId={}; revoked {} active session(s)",
                    user.getId(), revokedCount);
            throw new UnauthorizedException("Your session was revoked for security. Please sign in again.");
        }

        // Enforce absolute session expiration (cannot be extended indefinitely by refreshing)
        Instant absoluteExpiry = storedToken.getSessionExpiresAt() != null
                ? storedToken.getSessionExpiresAt()
                : storedToken.getExpiresAt();
        if (absoluteExpiry.isBefore(now) || storedToken.getExpiresAt().isBefore(now)) {
            storedToken.setRevoked(true);
            refreshTokenRepository.save(storedToken);
            throw new UnauthorizedException("Your session has expired. Please sign in again.");
        }

        // Enforce inactivity timeout
        AppProperties.Session sessionCfg = appProperties.getAuth().getSession();
        Instant lastActivity = storedToken.getLastActivityAt() != null
                ? storedToken.getLastActivityAt()
                : (storedToken.getCreatedAt() != null ? storedToken.getCreatedAt() : now);
        Instant inactivityDeadline = lastActivity.plus(Duration.ofDays(sessionCfg.getInactivityTimeoutDays()));
        if (inactivityDeadline.isBefore(now)) {
            storedToken.setRevoked(true);
            refreshTokenRepository.save(storedToken);
            throw new UnauthorizedException("You were signed out due to inactivity. Please sign in again.");
        }

        if (!user.isEnabled()) {
            throw new UnauthorizedException("This account is disabled. Please contact support.");
        }

        String newRawRefreshToken = TokenHashUtil.generateOpaqueToken();
        String newRefreshHash = TokenHashUtil.sha256Hex(newRawRefreshToken);

        storedToken.setRevoked(true);
        storedToken.setReplacedByTokenHash(newRefreshHash);
        refreshTokenRepository.save(storedToken);

        // Preserve original absoluteExpiry & rememberMe flag; update lastActivityAt
        RefreshToken replacement = RefreshToken.builder()
                .tokenHash(newRefreshHash)
                .user(user)
                .rememberMe(storedToken.isRememberMe())
                .sessionExpiresAt(absoluteExpiry)
                .expiresAt(absoluteExpiry)
                .lastActivityAt(now)
                .userAgent(truncateUserAgent(userAgent))
                .revoked(false)
                .build();
        refreshTokenRepository.save(replacement);

        CustomUserDetails userDetails = new CustomUserDetails(user);
        String newAccessToken = jwtService.generateAccessToken(userDetails);
        long remainingSeconds = Math.max(0, Duration.between(now, absoluteExpiry).getSeconds());

        AuthResponse response = AuthResponse.bearerCookie(
                newAccessToken,
                jwtService.getAccessTokenExpirationSeconds(),
                storedToken.isRememberMe(),
                UserSummaryDto.from(user)
        );
        return new AuthSessionResult(response, newRawRefreshToken, storedToken.isRememberMe(), remainingSeconds);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            return;
        }
        String presentedHash = TokenHashUtil.sha256Hex(rawRefreshToken.trim());
        refreshTokenRepository.findByTokenHash(presentedHash).ifPresent(token -> {
            if (!token.isRevoked()) {
                token.setRevoked(true);
                refreshTokenRepository.save(token);
            }
        });
    }

    @Transactional
    public void logoutAll(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        refreshTokenRepository.revokeAllActiveByUser(user);
    }

    @Transactional
    public OtpDispatchResponse forgotPassword(ForgotPasswordRequest request, String clientIp) {
        String normalizedEmail = normalizeEmail(request.email());
        Optional<User> userOpt = userRepository.findByEmail(normalizedEmail);
        if (userOpt.isPresent() && userOpt.get().isEnabled()) {
            otpService.issueAndSendOtp(normalizedEmail, userOpt.get().getFullName(), OtpPurpose.PASSWORD_RESET, clientIp);
        }

        // Always return neutral response to prevent email enumeration.
        return new OtpDispatchResponse(
                normalizedEmail,
                otpService.getExpirySeconds(),
                otpService.getResendCooldownSeconds()
        );
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public void resetPassword(ResetPasswordRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        if (!request.newPassword().equals(request.confirmPassword())) {
            throw new BadRequestException("New password and confirmation password do not match");
        }

        otpService.verifyAndConsumeOtp(normalizedEmail, request.otp(), OtpPurpose.PASSWORD_RESET);

        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new BadRequestException("Invalid or expired password reset request."));

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setEmailVerified(true);
        userRepository.save(user);

        // Revoke all existing active sessions after password reset.
        int revoked = refreshTokenRepository.revokeAllActiveByUser(user);
        log.info("Password reset completed for userId={}; revoked {} active session(s)", user.getId(), revoked);
    }

    @Transactional(readOnly = true)
    public UserSummaryDto getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return UserSummaryDto.from(user);
    }

    private AuthSessionResult issueSession(User user, boolean rememberMe, Instant existingAbsoluteExpiry, String userAgent) {
        Instant now = Instant.now();
        AppProperties.Session sessionCfg = appProperties.getAuth().getSession();

        Instant absoluteExpiry = existingAbsoluteExpiry != null
                ? existingAbsoluteExpiry
                : (rememberMe
                        ? now.plus(Duration.ofDays(sessionCfg.getRememberMeMaxDays()))
                        : now.plus(Duration.ofHours(sessionCfg.getNormalSessionHours())));

        CustomUserDetails userDetails = new CustomUserDetails(user);
        String accessToken = jwtService.generateAccessToken(userDetails);

        String rawRefreshToken = TokenHashUtil.generateOpaqueToken();
        String refreshHash = TokenHashUtil.sha256Hex(rawRefreshToken);

        RefreshToken refreshToken = RefreshToken.builder()
                .tokenHash(refreshHash)
                .user(user)
                .rememberMe(rememberMe)
                .sessionExpiresAt(absoluteExpiry)
                .expiresAt(absoluteExpiry)
                .lastActivityAt(now)
                .userAgent(truncateUserAgent(userAgent))
                .revoked(false)
                .build();
        refreshTokenRepository.save(refreshToken);

        long maxAgeSeconds = Math.max(0, Duration.between(now, absoluteExpiry).getSeconds());
        AuthResponse response = AuthResponse.bearerCookie(
                accessToken,
                jwtService.getAccessTokenExpirationSeconds(),
                rememberMe,
                UserSummaryDto.from(user)
        );
        return new AuthSessionResult(response, rawRefreshToken, rememberMe, maxAgeSeconds);
    }

    private String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private String truncateUserAgent(String userAgent) {
        if (!StringUtils.hasText(userAgent)) {
            return null;
        }
        String trimmed = userAgent.trim();
        return trimmed.length() > 255 ? trimmed.substring(0, 255) : trimmed;
    }
}
