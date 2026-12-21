package com.famcura.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Strongly-typed configuration for all {@code famcura.*} properties.
 *
 * Why this is better than scattering {@code @Value("${...}")} across classes:
 * - Single source of truth for app configuration.
 * - IDE autocomplete and compile-time type safety.
 * - Easy to mock or override in unit tests.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "famcura")
public class AppProperties {

    private App app = new App();
    private Jwt jwt = new Jwt();
    private Gemini gemini = new Gemini();
    private Storage storage = new Storage();
    private Cors cors = new Cors();

    @Getter
    @Setter
    public static class App {
        private String name = "FamCura AI";
        private String version = "0.1.0";
    }

    @Getter
    @Setter
    public static class Jwt {
        private String secret = "";
        /** Default: 15 minutes in milliseconds. */
        private long accessTokenExpirationMs = 900_000L;
        /** Default: 7 days in milliseconds. */
        private long refreshTokenExpirationMs = 604_800_000L;
    }

    @Getter
    @Setter
    public static class Gemini {
        private String apiKey = "";
        private String model = "gemini-2.5-flash";
        private String baseUrl = "https://generativelanguage.googleapis.com/v1beta";
    }

    @Getter
    @Setter
    public static class Storage {
        private String provider = "local";
        private String localDir = "./uploads";
    }

    @Getter
    @Setter
    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of(
                "http://localhost:5500",
                "http://127.0.0.1:5500",
                "http://localhost:3000",
                "http://localhost:8080"
        ));
    }
}
