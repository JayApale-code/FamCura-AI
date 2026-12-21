package com.famcura.service.auth;

import com.famcura.dto.auth.AuthResponse;
import com.famcura.dto.auth.LoginRequest;
import com.famcura.dto.auth.RefreshTokenRequest;
import com.famcura.dto.auth.RegisterRequest;
import com.famcura.entity.RefreshToken;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import com.famcura.exception.ConflictException;
import com.famcura.exception.UnauthorizedException;
import com.famcura.repository.RefreshTokenRepository;
import com.famcura.repository.UserRepository;
import com.famcura.security.CustomUserDetails;
import com.famcura.security.JwtService;
import com.famcura.security.TokenHashUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private JwtService jwtService;

    @InjectMocks
    private AuthService authService;

    private User buildUser(Long id, String email) {
        User user = User.builder()
                .fullName("Rohan Patel")
                .email(email)
                .passwordHash("hashed-pw")
                .role(Role.USER)
                .enabled(true)
                .emailVerified(false)
                .build();
        user.setId(id);
        return user;
    }

    @Test
    void registerNormalizesEmailHashesPasswordAndStoresHashedRefreshToken() {
        RegisterRequest req = new RegisterRequest("  Rohan Patel  ", "  Rohan@Example.COM ", "StrongPass1", "9876543210");
        User saved = buildUser(1L, "rohan@example.com");

        when(userRepository.existsByEmail("rohan@example.com")).thenReturn(false);
        when(passwordEncoder.encode("StrongPass1")).thenReturn("$2a$10$encoded");
        when(userRepository.save(any(User.class))).thenReturn(saved);
        when(jwtService.generateAccessToken(any(CustomUserDetails.class))).thenReturn("access.jwt.token");
        when(jwtService.calculateRefreshTokenExpiry()).thenReturn(Instant.now().plusSeconds(3600));
        when(jwtService.getAccessTokenExpirationSeconds()).thenReturn(900L);

        AuthResponse response = authService.register(req);

        assertThat(response.accessToken()).isEqualTo("access.jwt.token");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.refreshToken()).isNotBlank();
        assertThat(response.user().email()).isEqualTo("rohan@example.com");

        ArgumentCaptor<RefreshToken> tokenCaptor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(tokenCaptor.capture());
        String storedHash = tokenCaptor.getValue().getTokenHash();
        assertThat(storedHash).isNotEqualTo(response.refreshToken());
        assertThat(storedHash).isEqualTo(TokenHashUtil.sha256Hex(response.refreshToken()));
    }

    @Test
    void registerDuplicateEmailThrowsConflict() {
        when(userRepository.existsByEmail("dup@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Dup User", "dup@example.com", "StrongPass1", null)
        )).isInstanceOf(ConflictException.class);
    }

    @Test
    void loginWithBadCredentialsThrowsUnauthorized() {
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("bad"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("rohan@example.com", "wrong")))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("Invalid email or password");
    }

    @Test
    void refreshRotatesTokenAndLinksReplacement() {
        User user = buildUser(1L, "rohan@example.com");
        String oldRaw = "old-refresh-token";
        RefreshToken existing = RefreshToken.builder()
                .tokenHash(TokenHashUtil.sha256Hex(oldRaw))
                .user(user)
                .expiresAt(Instant.now().plusSeconds(3600))
                .revoked(false)
                .build();

        when(refreshTokenRepository.findByTokenHash(TokenHashUtil.sha256Hex(oldRaw)))
                .thenReturn(Optional.of(existing));
        when(jwtService.generateAccessToken(any(CustomUserDetails.class))).thenReturn("new.access.jwt");
        when(jwtService.calculateRefreshTokenExpiry()).thenReturn(Instant.now().plusSeconds(3600));
        when(jwtService.getAccessTokenExpirationSeconds()).thenReturn(900L);

        AuthResponse response = authService.refresh(new RefreshTokenRequest(oldRaw));

        assertThat(existing.isRevoked()).isTrue();
        assertThat(existing.getReplacedByTokenHash())
                .isEqualTo(TokenHashUtil.sha256Hex(response.refreshToken()));
        assertThat(response.refreshToken()).isNotEqualTo(oldRaw);
        assertThat(response.accessToken()).isEqualTo("new.access.jwt");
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

        assertThatThrownBy(() -> authService.refresh(new RefreshTokenRequest(stolenRaw)))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("revoked");

        verify(refreshTokenRepository).revokeAllActiveByUser(user);
    }

    @Test
    void refreshExpiredTokenMarksRevokedAndThrowsUnauthorized() {
        User user = buildUser(1L, "rohan@example.com");
        String expiredRaw = "expired-token";
        RefreshToken expired = RefreshToken.builder()
                .tokenHash(TokenHashUtil.sha256Hex(expiredRaw))
                .user(user)
                .expiresAt(Instant.now().minusSeconds(10))
                .revoked(false)
                .build();

        when(refreshTokenRepository.findByTokenHash(TokenHashUtil.sha256Hex(expiredRaw)))
                .thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> authService.refresh(new RefreshTokenRequest(expiredRaw)))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("expired");

        assertThat(expired.isRevoked()).isTrue();
        verify(refreshTokenRepository).save(expired);
    }
}
