package com.growfin.export.query;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public record InvoiceQuery(String sql, List<Object> params) {

    public static InvoiceQuery of(
            List<ExportColumn> columns,
            ExportFilters filters) {

        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("At least one column is required");
        }

        ExportFilters effectiveFilters = filters == null
                ? new ExportFilters(null, null, null, null, null)
                : filters;

        String selectedColumns = columns.stream()
                .map(ExportColumn::sqlExpression)
                .collect(Collectors.joining(", "));

        StringBuilder sql = new StringBuilder(
                "SELECT " + selectedColumns + " FROM invoice WHERE 1=1");

        List<Object> params = new ArrayList<>();

        if (effectiveFilters.status() != null && !effectiveFilters.status().isEmpty()) {
            String placeholders = effectiveFilters.status().stream()
                    .map(s -> "?")
                    .collect(Collectors.joining(", "));
            sql.append(" AND status IN (").append(placeholders).append(")");
            params.addAll(effectiveFilters.status());
        }

        if (effectiveFilters.issuedFrom() != null) {
            sql.append(" AND issued_on >= ?");
            params.add(effectiveFilters.issuedFrom());
        }

        if (effectiveFilters.issuedTo() != null) {
            sql.append(" AND issued_on <= ?");
            params.add(effectiveFilters.issuedTo());
        }

        if (effectiveFilters.amountMin() != null) {
            sql.append(" AND amount >= ?");
            params.add(effectiveFilters.amountMin());
        }

        if (effectiveFilters.amountMax() != null) {
            sql.append(" AND amount <= ?");
            params.add(effectiveFilters.amountMax());
        }

        sql.append(" ORDER BY id ASC");

        return new InvoiceQuery(sql.toString(), List.copyOf(params));
    }
}
