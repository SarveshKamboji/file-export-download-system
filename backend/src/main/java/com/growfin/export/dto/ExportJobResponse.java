package com.growfin.export.dto;

import java.time.OffsetDateTime;

public record ExportJobResponse(
        long id,
        long definitionId,
        String status,
        Long rowCount,
        Long fileSize,
        OffsetDateTime createdAt,
        OffsetDateTime finishedAt,
        OffsetDateTime expiresAt,
        String lastError
) {
}
