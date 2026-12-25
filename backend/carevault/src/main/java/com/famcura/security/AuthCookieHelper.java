package com.famcura.security;

import com.famcura.config.AppProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * Manages the HttpOnly refresh-token cookie for secure session persistence.
 *
 * Remember Me checked   -> persistent cookie with Max-Age = remaining session lifetime (up to 30 days).
 * Remember Me unchecked -> browser session cookie (no Max-Age), cleared when the browser closes.
 */
@Component
@RequiredArgsConstructor
public class AuthCookieHelper {

    private static final String COOKIE_PATH = "/api/v1/auth";

    private final AppProperties appProperties;

    public void writeRefreshCookie(
            HttpServletResponse response,
            String rawRefreshToken,
            boolean rememberMe,
            long maxAgeSeconds
    ) {
        AppProperties.Cookie cfg = appProperties.getAuth().getCookie();
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(cfg.getName(), rawRefreshToken)
                .httpOnly(true)
                .secure(cfg.isSecure())
                .sameSite(cfg.getSameSite())
                .path(COOKIE_PATH);

        if (rememberMe && maxAgeSeconds > 0) {
            builder.maxAge(Duration.ofSeconds(maxAgeSeconds));
        }

        response.addHeader(HttpHeaders.SET_COOKIE, builder.build().toString());
    }

    public void clearRefreshCookie(HttpServletResponse response) {
        AppProperties.Cookie cfg = appProperties.getAuth().getCookie();
        ResponseCookie cleared = ResponseCookie.from(cfg.getName(), "")
                .httpOnly(true)
                .secure(cfg.isSecure())
                .sameSite(cfg.getSameSite())
                .path(COOKIE_PATH)
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cleared.toString());
    }

    public String readRefreshCookie(HttpServletRequest request) {
        if (request == null || request.getCookies() == null) {
            return null;
        }
        String cookieName = appProperties.getAuth().getCookie().getName();
        for (Cookie cookie : request.getCookies()) {
            if (cookieName.equals(cookie.getName()) && StringUtils.hasText(cookie.getValue())) {
                return cookie.getValue().trim();
            }
        }
        return null;
    }
}
