package com.growfin.export.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

public record CreateExportDefinitionRequest(
        @NotBlank @Size(max = 100) String name,
        @NotEmpty List<@NotBlank String> columns,
        Map<String, Object> filters,
        @Pattern(regexp = "CSV") String format) {
}