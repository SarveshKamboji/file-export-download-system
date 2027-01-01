package com.growfin.export.service;

import com.growfin.export.api.ApiException;
import com.growfin.export.api.FieldError;
import com.growfin.export.query.ExportColumn;
import com.growfin.export.query.ExportFilters;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class ExportSpecValidator {

    public record CheckedSpec(List<ExportColumn> columns, ExportFilters filters) {
    }

    private final JsonMapper json;

    public ExportSpecValidator(JsonMapper json) {
        this.json = json;
    }

    public CheckedSpec validate(List<String> columns, Map<String, Object> filters) {
        if (columns == null || columns.isEmpty() || new HashSet<>(columns).size() != columns.size()) {
            throw invalid("Columns must be non-empty and unique",
                    List.of(new FieldError("columns", "must be non-empty and unique")));
        }

        List<ExportColumn> checkedColumns = new ArrayList<>(columns.size());
        for (String col : columns) {
            try {
                checkedColumns.add(ExportColumn.fromKey(col));
            } catch (IllegalArgumentException e) {
                throw invalid("Unknown column: " + col,
                        List.of(new FieldError("columns", "unknown column: " + col)));
            }
        }

        Map<String, Object> effectiveFilters = filters == null ? Map.of() : filters;
        for (String key : effectiveFilters.keySet()) {
            if (!ExportFilters.KEYS.contains(key)) {
                throw invalid("Unknown filter: " + key,
                        List.of(new FieldError("filters." + key, "unknown filter")));
            }
        }

        try {
            ExportFilters checkedFilters = json.convertValue(effectiveFilters, ExportFilters.class);
            return new CheckedSpec(List.copyOf(checkedColumns), checkedFilters);
        } catch (RuntimeException e) {
            String detail = extractValidationMessage(e);
            throw invalid(detail, List.of(new FieldError("filters", detail)));
        }
    }

    public Map<String, Object> mergeFilters(Map<String, Object> base, Map<String, Object> overrides) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (base != null) {
            merged.putAll(base);
        }
        if (overrides != null) {
            for (var entry : overrides.entrySet()) {
                if (entry.getValue() == null) {
                    merged.remove(entry.getKey());
                } else {
                    merged.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return merged;
    }

    private static String extractValidationMessage(RuntimeException e) {
        Throwable cur = e;
        while (cur != null) {
            if (cur instanceof IllegalArgumentException iae && iae.getMessage() != null) {
                return iae.getMessage();
            }
            cur = cur.getCause();
        }
        return "Invalid filter values";
    }

    public static ApiException invalid(String message, List<FieldError> fieldErrors) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, fieldErrors);
    }
}
