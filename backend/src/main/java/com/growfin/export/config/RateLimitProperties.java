package com.growfin.export.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        int loginPerMinute,
        int exportPerMinute,
        int previewPerMinute,
        int maxActiveExports,
        long activeExportRetryAfterSeconds
) {
    public RateLimitProperties {
        if (loginPerMinute <= 0) loginPerMinute = 10;
        if (exportPerMinute <= 0) exportPerMinute = 10;
        if (previewPerMinute <= 0) previewPerMinute = 30;
        if (maxActiveExports <= 0) maxActiveExports = 5;
        if (activeExportRetryAfterSeconds <= 0) activeExportRetryAfterSeconds = 30;
    }

    public static RateLimitProperties defaults() {
        return new RateLimitProperties(true, 10, 10, 30, 5, 30);
    }
}
