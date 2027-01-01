package com.growfin.export.repository;

import com.growfin.export.query.InvoiceQuery;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class ExportDefinitionRepository {

    public record Row(long id, String name, String columnsJson, String filtersJson,
                      String format, OffsetDateTime createdAt, OffsetDateTime updatedAt) {}

    private static final RowMapper<Row> MAPPER = (rs, n) -> new Row(
            rs.getLong("id"), rs.getString("name"), rs.getString("columns"),
            rs.getString("filters"), rs.getString("format"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class));

    private final JdbcTemplate jdbc;

    public ExportDefinitionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Row insert(String owner, String name, String columnsJson, String filtersJson) {
        return jdbc.queryForObject("""
                INSERT INTO export_definition (owner, name, columns, filters)
                VALUES (?, ?, ?::jsonb, ?::jsonb)
                RETURNING *
                """, MAPPER, owner, name, columnsJson, filtersJson);
    }

    public Optional<Row> findById(long id) {
        return jdbc.query("SELECT * FROM export_definition "
                        + "WHERE id = ? AND deleted_at IS NULL", MAPPER, id)
                .stream().findFirst();
    }

    public List<Row> listAll(int page, int size) {
        return jdbc.query("SELECT * FROM export_definition WHERE deleted_at IS NULL "
                        + "ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                MAPPER, size, (long) page * size);
    }

    public long countAll() {
        Long total = jdbc.queryForObject(
                "SELECT count(*) FROM export_definition WHERE deleted_at IS NULL",
                Long.class);
        return total == null ? 0L : total;
    }

    public Optional<Row> update(long id, String name, String columnsJson, String filtersJson) {
        return jdbc.query("""
                UPDATE export_definition
                SET name = ?, columns = ?::jsonb, filters = ?::jsonb, updated_at = now()
                WHERE id = ? AND deleted_at IS NULL
                RETURNING *
                """, MAPPER, name, columnsJson, filtersJson, id).stream().findFirst();
    }

    /** Soft delete: the row stays so old export jobs still point to it. */
    public boolean delete(long id) {
        return jdbc.update("UPDATE export_definition SET deleted_at = now() "
                + "WHERE id = ? AND deleted_at IS NULL", id) == 1;
    }

    public List<List<String>> preview(InvoiceQuery query, int columnCount) {
        return jdbc.query(query.sql() + " LIMIT 10", (rs, n) -> {
            List<String> values = new ArrayList<>(columnCount);
            for (int i = 1; i <= columnCount; i++) values.add(rs.getString(i));
            return values;
        }, query.params().toArray());
    }
}
