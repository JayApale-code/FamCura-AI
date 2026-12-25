package com.famcura.service.auth;

import com.famcura.config.AppProperties;
import com.famcura.entity.EmailVerificationOtp;
import com.famcura.entity.OtpPurpose;
import com.famcura.exception.BadRequestException;
import com.famcura.repository.EmailVerificationOtpRepository;
import com.famcura.repository.PendingRegistrationRepository;
import com.famcura.security.TokenHashUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Generates, hashes, rate-limits, verifies, and cleans up 6-digit email OTPs.
 *
 * Security controls:
 * - Cryptographically random 6-digit codes via {@link SecureRandom}.
 * - Only SHA-256 hashes are persisted (never plaintext OTPs).
 * - Constant-time hash comparison prevents timing side-channel attacks.
 * - Enforces expiry (5 min), attempt limits (5), resend cooldown (60 s),
 *   email hourly cap, IP hourly cap, and single-use consumption.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OtpService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final EmailVerificationOtpRepository otpRepository;
    private final PendingRegistrationRepository pendingRegistrationRepository;
    private final EmailService emailService;
    private final AppProperties appProperties;

    @Transactional
    public void issueAndSendOtp(String email, String recipientName, OtpPurpose purpose, String clientIp) {
        AppProperties.Otp cfg = appProperties.getAuth().getOtp();
        Instant now = Instant.now();

        // Resend cooldown check
        Optional<EmailVerificationOtp> latest = otpRepository
                .findTopByEmailAndPurposeOrderByCreatedAtDesc(email, purpose);
        if (latest.isPresent() && latest.get().getCreatedAt() != null) {
            Instant allowedAfter = latest.get().getCreatedAt().plusSeconds(cfg.getResendCooldownSeconds());
            if (now.isBefore(allowedAfter)) {
                long remaining = Math.max(1, Duration.between(now, allowedAfter).getSeconds());
                throw new BadRequestException("Please wait " + remaining + " seconds before requesting a new code.");
            }
        }

        // Email-based hourly rate limit
        Instant oneHourAgo = now.minus(Duration.ofHours(1));
        long emailCount = otpRepository.countByEmailAndPurposeAndCreatedAtAfter(email, purpose, oneHourAgo);
        if (emailCount >= cfg.getMaxPerEmailPerHour()) {
            throw new BadRequestException("Too many verification code requests for this email. Please try again later.");
        }

        // IP-based hourly rate limit
        if (StringUtils.hasText(clientIp)) {
            long ipCount = otpRepository.countByRequestIpAndCreatedAtAfter(clientIp, oneHourAgo);
            if (ipCount >= cfg.getMaxPerIpPerHour()) {
                throw new BadRequestException("Too many verification requests from this network. Please try again later.");
            }
        }

        // Invalidate any previous unused OTPs for the same email + purpose
        otpRepository.invalidateActiveOtps(email, purpose);

        String rawOtp = generateSixDigitOtp();
        String otpHash = TokenHashUtil.sha256Hex(rawOtp);

        EmailVerificationOtp entity = EmailVerificationOtp.builder()
                .email(email)
                .purpose(purpose)
                .otpHash(otpHash)
                .expiresAt(now.plus(Duration.ofMinutes(cfg.getExpiryMinutes())))
                .attempts(0)
                .maxAttempts(cfg.getMaxAttempts())
                .used(false)
                .requestIp(truncateIp(clientIp))
                .build();
        otpRepository.save(entity);

        // Send AFTER saving; if SMTP throws, transaction rolls back cleanly.
        emailService.sendOtpEmail(email, recipientName, rawOtp, purpose, cfg.getExpiryMinutes());
    }

    /**
     * Validates and consumes an active OTP.
     * Uses {@code noRollbackFor = BadRequestException.class} so failed attempt counts
     * and expired/exhausted status updates are committed to MySQL.
     */
    @Transactional(noRollbackFor = BadRequestException.class)
    public void verifyAndConsumeOtp(String email, String rawOtp, OtpPurpose purpose) {
        EmailVerificationOtp otp = otpRepository
                .findTopByEmailAndPurposeAndUsedFalseOrderByCreatedAtDesc(email, purpose)
                .orElseThrow(() -> new BadRequestException("Invalid or expired verification code."));

        Instant now = Instant.now();
        if (otp.getExpiresAt().isBefore(now)) {
            otp.setUsed(true);
            otpRepository.save(otp);
            throw new BadRequestException("Verification code has expired. Please request a new code.");
        }

        if (otp.getAttempts() >= otp.getMaxAttempts()) {
            otp.setUsed(true);
            otpRepository.save(otp);
            throw new BadRequestException("Too many incorrect attempts. Please request a new verification code.");
        }

        String presentedHash = TokenHashUtil.sha256Hex(rawOtp.trim());
        boolean matched = MessageDigest.isEqual(
                otp.getOtpHash().getBytes(StandardCharsets.UTF_8),
                presentedHash.getBytes(StandardCharsets.UTF_8)
        );

        if (!matched) {
            otp.setAttempts(otp.getAttempts() + 1);
            if (otp.getAttempts() >= otp.getMaxAttempts()) {
                otp.setUsed(true);
            }
            otpRepository.save(otp);
            int remaining = Math.max(0, otp.getMaxAttempts() - otp.getAttempts());
            throw new BadRequestException(
                    remaining > 0
                            ? "Incorrect verification code. " + remaining + " attempt(s) remaining."
                            : "Too many incorrect attempts. Please request a new verification code."
            );
        }

        otp.setUsed(true);
        otpRepository.save(otp);
    }

    /**
     * Periodic cleanup of expired OTPs and stale pending registrations (runs hourly).
     */
    @Scheduled(fixedRate = 3_600_000L)
    @Transactional
    public void cleanupExpiredRecords() {
        Instant cutoff = Instant.now().minus(Duration.ofHours(1));
        int otpsRemoved = otpRepository.deleteExpiredOrOldUsed(cutoff);
        int pendingRemoved = pendingRegistrationRepository.deleteExpired(Instant.now());
        if (otpsRemoved > 0 || pendingRemoved > 0) {
            log.info("Cleaned up {} expired OTP record(s) and {} stale pending registration(s)",
                    otpsRemoved, pendingRemoved);
        }
    }

    public int getExpirySeconds() {
        return appProperties.getAuth().getOtp().getExpiryMinutes() * 60;
    }

    public int getResendCooldownSeconds() {
        return appProperties.getAuth().getOtp().getResendCooldownSeconds();
    }

    private String generateSixDigitOtp() {
        int code = SECURE_RANDOM.nextInt(1_000_000);
        return String.format("%06d", code);
    }

    private String truncateIp(String ip) {
        if (!StringUtils.hasText(ip)) {
            return null;
        }
        String trimmed = ip.trim();
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }
}
