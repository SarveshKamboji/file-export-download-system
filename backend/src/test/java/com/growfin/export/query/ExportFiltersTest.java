package com.growfin.export.query;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExportFiltersTest {

    @Test
    void acceptsValidFilters() {
        var filters = new ExportFilters(
                List.of("PAID", "OVERDUE"),
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 3, 31),
                BigDecimal.ZERO,
                new BigDecimal("5000.00")
        );

        assertThat(filters.status()).containsExactly("PAID", "OVERDUE");
    }

    @Test
    void rejectsUnknownStatusOrNullElement() {
        assertThatThrownBy(() -> new ExportFilters(List.of("UNKNOWN"), null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid invoice status");

        assertThatThrownBy(() -> new ExportFilters(Arrays.asList("PAID", null), null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid invoice status");
    }

    @Test
    void rejectsInvertedDateRange() {
        assertThatThrownBy(() -> new ExportFilters(
                null,
                LocalDate.of(2026, 4, 1),
                LocalDate.of(2026, 3, 31),
                null,
                null
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("issuedFrom must be on or before issuedTo");
    }

    @Test
    void rejectsInvertedAmountRange() {
        assertThatThrownBy(() -> new ExportFilters(
                null,
                null,
                null,
                new BigDecimal("500.00"),
                new BigDecimal("100.00")
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("amountMin must be less than or equal to amountMax");
    }
}
