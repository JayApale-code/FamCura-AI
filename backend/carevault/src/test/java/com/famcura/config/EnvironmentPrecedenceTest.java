package com.famcura.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EnvironmentPrecedenceTest {

    @Test
    void osEnvOverridesLocalFallbackProperty() {
        MockEnvironment env = new MockEnvironment();
        // Lowest precedence: application.properties placeholder
        env.getPropertySources().addLast(new MapPropertySource("application", Map.of(
                "spring.datasource.password", "${DB_PASSWORD:}"
        )));
        // Middle precedence: application-local.properties fallback
        env.getPropertySources().addBefore("application", new MapPropertySource("application-local", Map.of(
                "DB_PASSWORD", "local-fallback-value"
        )));

        assertThat(env.getProperty("spring.datasource.password")).isEqualTo("local-fallback-value");

        // Highest precedence: OS environment variable
        env.getPropertySources().addFirst(new MapPropertySource("systemEnvironment", Map.of(
                "DB_PASSWORD", "os-env-override-value"
        )));

        assertThat(env.getProperty("spring.datasource.password")).isEqualTo("os-env-override-value");
    }
}
