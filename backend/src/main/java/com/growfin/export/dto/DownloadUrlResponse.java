package com.growfin.export.dto;

import java.time.OffsetDateTime;

public record DownloadUrlResponse(String url, OffsetDateTime urlExpiresAt) {
}
