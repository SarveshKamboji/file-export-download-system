
package com.growfin.export.query;

import java.util.Arrays;

public enum ExportColumn {

    ID("id", "id"),
    INVOICE_NO("invoiceNo", "invoice_no"),
    CUSTOMER_NAME("customerName", "customer_name"),
    AMOUNT("amount", "amount"),
    CURRENCY("currency", "currency"),
    STATUS("status", "status"),
    ISSUED_ON("issuedOn", "issued_on"),
    DUE_ON("dueOn", "due_on");

    private final String key;
    private final String sqlExpression;

    ExportColumn(String key, String sqlExpression) {
        this.key = key;
        this.sqlExpression = sqlExpression;
    }

    public String key() {
        return key;
    }

    public String sqlExpression() {
        return sqlExpression;
    }

    public static ExportColumn fromKey(String key) {
        return Arrays.stream(values())
                .filter(column -> column.key.equals(key))
                .findFirst()
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Unsupported export column: " + key));
    }
}
