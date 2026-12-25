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
    private WebPush webPush = new WebPush();
    private Reminder reminder = new Reminder();
    private Mail mail = new Mail();
    private Auth auth = new Auth();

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

    @Getter
    @Setter
    public static class WebPush {
        /** Base64url-encoded uncompressed EC P-256 public key (65 bytes). */
        private String publicKey = "";
        /** Base64url-encoded EC P-256 private scalar (32 bytes). */
        private String privateKey = "";
        /** VAPID subject (mailto: or https:// origin). */
        private String subject = "mailto:admin@famcura.local";
    }

    @Getter
    @Setter
    public static class Reminder {
        private boolean schedulerEnabled = true;
        private long pollIntervalMs = 60_000L;
        private int lookaheadHours = 24;
    }

    @Getter
    @Setter
    public static class Mail {
        private String from = "";
    }

    @Getter
    @Setter
    public static class Auth {
        private Session session = new Session();
        private Otp otp = new Otp();
        private Cookie cookie = new Cookie();
    }

    @Getter
    @Setter
    public static class Session {
        /** Absolute max lifetime for Remember Me sessions (never extended indefinitely). */
        private int rememberMeMaxDays = 30;
        /** Inactivity timeout for persistent sessions (reset on meaningful authenticated activity). */
        private int inactivityTimeoutDays = 14;
        /** Server-side max lifetime for normal non-Remember-Me logins. */
        private int normalSessionHours = 12;
    }

    @Getter
    @Setter
    public static class Otp {
        private int expiryMinutes = 5;
        private int maxAttempts = 5;
        private int resendCooldownSeconds = 60;
        private int maxPerEmailPerHour = 5;
        private int maxPerIpPerHour = 20;
        private int pendingRegistrationHours = 24;
    }

    @Getter
    @Setter
    public static class Cookie {
        private String name = "famcura_refresh";
        private boolean secure = false;
        private String sameSite = "Lax";
    }
}
