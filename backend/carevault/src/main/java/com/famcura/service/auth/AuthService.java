package com.famcura.service.auth;

import com.famcura.dto.auth.AuthResponse;
import com.famcura.dto.auth.LoginRequest;
import com.famcura.dto.auth.RefreshTokenRequest;
import com.famcura.dto.auth.RegisterRequest;
import com.famcura.dto.auth.UserSummaryDto;
import com.famcura.entity.RefreshToken;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.exception.ConflictException;
import com.famcura.exception.ResourceNotFoundException;
import com.famcura.exception.UnauthorizedException;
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

import java.time.Instant;
import java.util.Locale;

/**
 * Handles registration, login, rotating refresh tokens, logout, and profile lookup.
 *
 * Key security practices implemented:
 * - BCrypt password hashing.
 * - Normalized lowercase emails to prevent duplicate accounts like User@X.com vs user@x.com.
 * - SHA-256 hashed refresh tokens stored in MySQL (raw token only returned once to client).
 * - Automatic refresh token rotation and reuse detection.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ConflictException("An account with this email address already exists");
        }

        User user = User.builder()
                .fullName(request.fullName().trim())
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(request.password()))
                .phoneNumber(request.phoneNumber() == null ? null : request.phoneNumber().trim())
                .role(Role.USER)
                .enabled(true)
                .emailVerified(false)
                .build();

        User savedUser = userRepository.save(user);
        log.info("Registered new user account id={}", savedUser.getId());
        return issueTokenPair(savedUser);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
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

        return issueTokenPair(user);
    }

    /**
     * Rotates a valid refresh token.
     *
     * Note {@code noRollbackFor = UnauthorizedException.class}: when a revoked or
     * expired token is presented, we intentionally commit the revocation update
     * (including revoking all active sessions on reuse detection) even though we
     * respond with 401 Unauthorized.
     */
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public AuthResponse refresh(RefreshTokenRequest request) {
        String presentedHash = TokenHashUtil.sha256Hex(request.refreshToken().trim());
        RefreshToken storedToken = refreshTokenRepository.findByTokenHash(presentedHash)
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh token"));

        User user = storedToken.getUser();

        if (storedToken.isRevoked()) {
            // Reuse attack detected: invalidate every active session for this user.
            int revokedCount = refreshTokenRepository.revokeAllActiveByUser(user);
            log.warn("Refresh token reuse detected for userId={}; revoked {} active session(s)",
                    user.getId(), revokedCount);
            throw new UnauthorizedException("Refresh token has been revoked. Please sign in again.");
        }

        if (storedToken.getExpiresAt().isBefore(Instant.now())) {
            storedToken.setRevoked(true);
            refreshTokenRepository.save(storedToken);
            throw new UnauthorizedException("Refresh token has expired. Please sign in again.");
        }

        if (!user.isEnabled()) {
            throw new UnauthorizedException("This account is disabled. Please contact support.");
        }

        // Issue a fresh token pair and link the old token to its replacement.
        String newRawRefreshToken = TokenHashUtil.generateOpaqueToken();
        String newRefreshHash = TokenHashUtil.sha256Hex(newRawRefreshToken);

        storedToken.setRevoked(true);
        storedToken.setReplacedByTokenHash(newRefreshHash);
        refreshTokenRepository.save(storedToken);

        RefreshToken replacement = RefreshToken.builder()
                .tokenHash(newRefreshHash)
                .user(user)
                .expiresAt(jwtService.calculateRefreshTokenExpiry())
                .revoked(false)
                .build();
        refreshTokenRepository.save(replacement);

        CustomUserDetails userDetails = new CustomUserDetails(user);
        String newAccessToken = jwtService.generateAccessToken(userDetails);

        return AuthResponse.bearer(
                newAccessToken,
                newRawRefreshToken,
                jwtService.getAccessTokenExpirationSeconds(),
                UserSummaryDto.from(user)
        );
    }

    @Transactional
    public void logout(RefreshTokenRequest request) {
        String presentedHash = TokenHashUtil.sha256Hex(request.refreshToken().trim());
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

    @Transactional(readOnly = true)
    public UserSummaryDto getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return UserSummaryDto.from(user);
    }

    private AuthResponse issueTokenPair(User user) {
        CustomUserDetails userDetails = new CustomUserDetails(user);
        String accessToken = jwtService.generateAccessToken(userDetails);

        String rawRefreshToken = TokenHashUtil.generateOpaqueToken();
        String refreshHash = TokenHashUtil.sha256Hex(rawRefreshToken);

        RefreshToken refreshToken = RefreshToken.builder()
                .tokenHash(refreshHash)
                .user(user)
                .expiresAt(jwtService.calculateRefreshTokenExpiry())
                .revoked(false)
                .build();
        refreshTokenRepository.save(refreshToken);

        return AuthResponse.bearer(
                accessToken,
                rawRefreshToken,
                jwtService.getAccessTokenExpirationSeconds(),
                UserSummaryDto.from(user)
        );
    }

    private String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
