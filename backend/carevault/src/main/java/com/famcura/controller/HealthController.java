package com.famcura.controller;

import com.famcura.common.ApiResponse;
import com.famcura.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Public health and readiness endpoint.
 *
 * Exposes safe metadata and boolean configuration flags so you can verify
 * that secrets are loaded properly without ever exposing their actual values.
 */
@RestController
@RequestMapping("/api/v1/health")
@RequiredArgsConstructor
public class HealthController {

    private final AppProperties appProperties;

    @GetMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> health() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("status", "UP");
        status.put("service", appProperties.getApp().getName());
        status.put("version", appProperties.getApp().getVersion());
        status.put("storageProvider", appProperties.getStorage().getProvider());
        status.put("jwtConfigured", StringUtils.hasText(appProperties.getJwt().getSecret()));
        status.put("geminiConfigured", StringUtils.hasText(appProperties.getGemini().getApiKey()));
        return ResponseEntity.ok(ApiResponse.ok("FamCura AI backend is running", status));
    }
}
