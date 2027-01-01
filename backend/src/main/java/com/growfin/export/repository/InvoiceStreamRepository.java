package com.growfin.export.repository;

import com.growfin.export.query.InvoiceQuery;
import com.growfin.export.worker.ExportFormatWriter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

@Repository
public class InvoiceStreamRepository {

    private static final int FETCH_SIZE = 1000;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate readOnlyTx;

    public InvoiceStreamRepository(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        this.readOnlyTx = template;
    }

    public void stream(InvoiceQuery query, int columnCount, ExportFormatWriter.RowConsumer consumer)
            throws IOException {
        try {
            readOnlyTx.executeWithoutResult(txStatus -> jdbc.execute((Connection con) -> {
                try {
                    if (con.getAutoCommit()) {
                        con.setAutoCommit(false);
                    }
                    try (PreparedStatement ps = con.prepareStatement(
                            query.sql(),
                            ResultSet.TYPE_FORWARD_ONLY,
                            ResultSet.CONCUR_READ_ONLY)) {
                        ps.setFetchSize(FETCH_SIZE);
                        List<Object> params = query.params();
                        for (int i = 0; i < params.size(); i++) {
                            ps.setObject(i + 1, params.get(i));
                        }
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                List<String> row = new ArrayList<>(columnCount);
                                for (int c = 1; c <= columnCount; c++) {
                                    row.add(rs.getString(c));
                                }
                                consumer.accept(row);
                            }
                        }
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                } catch (SQLException e) {
                    throw new IllegalStateException("Failed to stream invoices", e);
                }
                return null;
            }));
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }
}
