package com.growfin.export.query;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record ExportFilters(
        List<String> status,
        LocalDate issuedFrom,
        LocalDate issuedTo,
        BigDecimal amountMin,
        BigDecimal amountMax
) {

    public static final Set<String> KEYS = Set.of(
            "status",
            "issuedFrom",
            "issuedTo",
            "amountMin",
            "amountMax"
    );

    public static final Set<String> ALLOWED_STATUSES = Set.of(
            "DRAFT", "SENT", "PAID", "OVERDUE"
    );

    public ExportFilters {
        if (status != null) {
            if (status.stream().anyMatch(Objects::isNull)
                    || !status.stream().allMatch(ALLOWED_STATUSES::contains)) {
                throw new IllegalArgumentException("Invalid invoice status");
            }
            status = List.copyOf(status);
        }

        if (issuedFrom != null && issuedTo != null && issuedFrom.isAfter(issuedTo)) {
            throw new IllegalArgumentException("issuedFrom must be on or before issuedTo");
        }

        if (amountMin != null && amountMax != null && amountMin.compareTo(amountMax) > 0) {
            throw new IllegalArgumentException("amountMin must be less than or equal to amountMax");
        }
    }
}
