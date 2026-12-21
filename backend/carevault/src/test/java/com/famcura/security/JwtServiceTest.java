package com.famcura.security;

import com.famcura.config.AppProperties;
import com.famcura.entity.Role;
import com.famcura.entity.User;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String VALID_BASE64_SECRET =
            Base64.getEncoder().encodeToString("famcura-ai-test-secret-key-at-least-32-bytes!".getBytes());

    private CustomUserDetails sampleUser() {
        User user = User.builder()
                .fullName("Asha Rao")
                .email("asha@example.com")
                .passwordHash("$2a$10$hashed")
                .role(Role.USER)
                .enabled(true)
                .build();
        user.setId(42L);
        return new CustomUserDetails(user);
    }

    @Test
    void generateAndValidateAccessToken() {
        AppProperties props = new AppProperties();
        props.getJwt().setSecret(VALID_BASE64_SECRET);
        props.getJwt().setAccessTokenExpirationMs(60_000L);

        JwtService jwtService = new JwtService(props);
        CustomUserDetails user = sampleUser();

        String token = jwtService.generateAccessToken(user);

        assertThat(jwtService.extractEmail(token)).isEqualTo("asha@example.com");
        assertThat(jwtService.extractUserId(token)).isEqualTo(42L);
        assertThat(jwtService.isTokenValid(token, "asha@example.com")).isTrue();
        assertThat(jwtService.isTokenValid(token, "other@example.com")).isFalse();
        assertThat(jwtService.isTokenValid(token + "tampered", "asha@example.com")).isFalse();
    }

    @Test
    void missingOrWeakSecretIsRejected() {
        AppProperties missingProps = new AppProperties();
        missingProps.getJwt().setSecret("");
        JwtService missingService = new JwtService(missingProps);

        assertThatThrownBy(() -> missingService.generateAccessToken(sampleUser()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET is not configured");

        AppProperties weakProps = new AppProperties();
        weakProps.getJwt().setSecret(Base64.getEncoder().encodeToString("too-short".getBytes()));
        JwtService weakService = new JwtService(weakProps);

        assertThatThrownBy(() -> weakService.generateAccessToken(sampleUser()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("256 bits");
    }

    @Test
    void expiredTokenIsRejected() throws InterruptedException {
        AppProperties props = new AppProperties();
        props.getJwt().setSecret(VALID_BASE64_SECRET);
        props.getJwt().setAccessTokenExpirationMs(5L);

        JwtService jwtService = new JwtService(props);
        String token = jwtService.generateAccessToken(sampleUser());
        Thread.sleep(25L);

        assertThat(jwtService.isTokenValid(token, "asha@example.com")).isFalse();
    }
}
