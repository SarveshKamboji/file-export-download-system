package com.growfin.export.dto;

import jakarta.validation.constraints.NotNull;

import java.util.Map;

public record CreateExportRequest(
        @NotNull Long definitionId,
        Map<String, Object> filters
) {
}
