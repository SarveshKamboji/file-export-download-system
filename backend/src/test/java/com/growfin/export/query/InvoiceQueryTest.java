package com.growfin.export.query;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InvoiceQueryTest {

    @Test
    void buildsParameterizedQueryWithAllFilters() {
        var filters = new ExportFilters(
                List.of("PAID", "OVERDUE"),
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 3, 31),
                BigDecimal.TEN,
                new BigDecimal("5000")
        );

        InvoiceQuery query = InvoiceQuery.of(
                List.of(ExportColumn.INVOICE_NO, ExportColumn.AMOUNT),
                filters
        );

        assertThat(query.sql()).isEqualTo(
                "SELECT invoice_no, amount FROM invoice WHERE 1=1"
                        + " AND status IN (?, ?)"
                        + " AND issued_on >= ?"
                        + " AND issued_on <= ?"
                        + " AND amount >= ?"
                        + " AND amount <= ?"
                        + " ORDER BY id ASC"
        );
        assertThat(query.params()).containsExactly(
                "PAID",
                "OVERDUE",
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 3, 31),
                BigDecimal.TEN,
                new BigDecimal("5000")
        );
    }

    @Test
    void handlesNullFiltersAndEmptyStatusList() {
        InvoiceQuery nullFilterQuery = InvoiceQuery.of(List.of(ExportColumn.ID), null);
        assertThat(nullFilterQuery.sql()).isEqualTo("SELECT id FROM invoice WHERE 1=1 ORDER BY id ASC");
        assertThat(nullFilterQuery.params()).isEmpty();

        InvoiceQuery emptyStatusQuery = InvoiceQuery.of(
                List.of(ExportColumn.ID),
                new ExportFilters(List.of(), null, null, null, null)
        );
        assertThat(emptyStatusQuery.sql()).isEqualTo("SELECT id FROM invoice WHERE 1=1 ORDER BY id ASC");
        assertThat(emptyStatusQuery.params()).isEmpty();
    }

    @Test
    void rejectsEmptyColumns() {
        assertThatThrownBy(() -> InvoiceQuery.of(List.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
