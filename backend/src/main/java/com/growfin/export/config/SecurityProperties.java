package com.growfin.export.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        String jwtSecret,
        long jwtTtlMinutes,
        String issuerUri,
        String jwkSetUri,
        String demoAdminPassword,
        String demoViewerPassword,
        List<String> allowedOrigins
) {
}
