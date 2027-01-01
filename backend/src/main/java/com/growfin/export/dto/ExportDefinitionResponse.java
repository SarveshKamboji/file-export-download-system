package com.growfin.export.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record ExportDefinitionResponse(
        long id,
        String name,
        List<String> columns,
        Map<String, Object> filters,
        String format,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}