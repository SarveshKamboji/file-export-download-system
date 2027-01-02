package com.growfin.export.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class ExportJobRepository {

    public record Row(
            long id,
            long definitionId,
            String owner,
            String columnsJson,
            String filtersJson,
            String status,
            int attempts,
            OffsetDateTime nextAttemptAt,
            OffsetDateTime lockedAt,
            Long rowCount,
            String fileKey,
            Long fileSize,
            OffsetDateTime expiresAt,
            String lastError,
            OffsetDateTime createdAt,
            OffsetDateTime finishedAt
    ) {
    }

    private static final RowMapper<Row> MAPPER = (rs, n) -> mapRow(rs);

    private final JdbcTemplate jdbc;

    public ExportJobRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Row insertQueued(long definitionId, String owner, String columnsJson, String filtersJson) {
        return jdbc.queryForObject("""
                INSERT INTO export_job (definition_id, owner, columns, filters, status)
                VALUES (?, ?, ?::jsonb, ?::jsonb, 'QUEUED')
                RETURNING *
                """, MAPPER, definitionId, owner, columnsJson, filtersJson);
    }

    public Optional<Row> find(long id, String owner) {
        return jdbc.query("SELECT * FROM export_job WHERE id = ? AND owner = ?", MAPPER, id, owner)
                .stream().findFirst();
    }

    public List<Row> list(
            String owner,
            String status,
            OffsetDateTime fromInclusive,
            OffsetDateTime toBound,
            boolean toExclusive,
            int page,
            int size) {
        StringBuilder sql = new StringBuilder("SELECT * FROM export_job WHERE 1=1");
        List<Object> params = new ArrayList<>();
        appendFilters(sql, params, owner, status, fromInclusive, toBound, toExclusive);
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?");
        params.add(size);
        params.add((long) page * size);
        return jdbc.query(sql.toString(), MAPPER, params.toArray());
    }

    public long count(
            String owner,
            String status,
            OffsetDateTime fromInclusive,
            OffsetDateTime toBound,
            boolean toExclusive) {
        StringBuilder sql = new StringBuilder("SELECT count(*) FROM export_job WHERE 1=1");
        List<Object> params = new ArrayList<>();
        appendFilters(sql, params, owner, status, fromInclusive, toBound, toExclusive);
        Long total = jdbc.queryForObject(sql.toString(), Long.class, params.toArray());
        return total == null ? 0L : total;
    }

    public long countActiveByOwner(String owner) {
        Long total = jdbc.queryForObject("""
                SELECT count(*) FROM export_job
                WHERE owner = ? AND status IN ('QUEUED', 'RUNNING')
                """, Long.class, owner);
        return total == null ? 0L : total;
    }

    public Optional<Row> claimNextJob() {
        return jdbc.query("""
                WITH next_job AS (
                  SELECT id FROM export_job
                  WHERE status = 'QUEUED' AND next_attempt_at <= now()
                  ORDER BY next_attempt_at ASC, id ASC
                  LIMIT 1
                  FOR UPDATE SKIP LOCKED
                )
                UPDATE export_job j
                SET status = 'RUNNING',
                    attempts = j.attempts + 1,
                    locked_at = now()
                FROM next_job
                WHERE j.id = next_job.id
                RETURNING j.*
                """, MAPPER).stream().findFirst();
    }

    public boolean refreshHeartbeat(long jobId, int attempts) {
        return jdbc.update("""
                UPDATE export_job
                SET locked_at = now()
                WHERE id = ? AND status = 'RUNNING' AND attempts = ?
                """, jobId, attempts) == 1;
    }

    public boolean markReady(
            long jobId,
            int attempts,
            long rowCount,
            String fileKey,
            long fileSize,
            OffsetDateTime expiresAt) {
        return jdbc.update("""
                UPDATE export_job
                SET status = 'READY',
                    locked_at = NULL,
                    row_count = ?,
                    file_key = ?,
                    file_size = ?,
                    expires_at = ?,
                    finished_at = now(),
                    last_error = NULL
                WHERE id = ? AND status = 'RUNNING' AND attempts = ?
                """, rowCount, fileKey, fileSize, expiresAt, jobId, attempts) == 1;
    }

    public boolean requeueWithDelay(
            long jobId,
            int attempts,
            OffsetDateTime nextAttemptAt,
            String error) {
        return jdbc.update("""
                UPDATE export_job
                SET status = 'QUEUED',
                    locked_at = NULL,
                    next_attempt_at = ?,
                    last_error = ?
                WHERE id = ? AND status = 'RUNNING' AND attempts = ?
                """, nextAttemptAt, error, jobId, attempts) == 1;
    }

    public boolean markFailed(long jobId, int attempts, String error) {
        return jdbc.update("""
                UPDATE export_job
                SET status = 'FAILED',
                    locked_at = NULL,
                    finished_at = now(),
                    last_error = ?
                WHERE id = ? AND status = 'RUNNING' AND attempts = ?
                """, error, jobId, attempts) == 1;
    }

    public int failStaleJobsAtMaxAttempts(OffsetDateTime staleBefore, int maxAttempts) {
        return jdbc.update("""
                UPDATE export_job
                SET status = 'FAILED',
                    locked_at = NULL,
                    finished_at = now(),
                    last_error = 'Worker lock expired after max attempts'
                WHERE status = 'RUNNING' AND locked_at < ? AND attempts >= ?
                """, staleBefore, maxAttempts);
    }

    public int requeueStaleJobs(
            OffsetDateTime staleBefore,
            int maxAttempts,
            OffsetDateTime firstRetryAt,
            OffsetDateTime secondRetryAt) {
        return jdbc.update("""
                UPDATE export_job
                SET status = 'QUEUED',
                    locked_at = NULL,
                    next_attempt_at = CASE WHEN attempts = 1 THEN ? ELSE ? END,
                    last_error = 'Worker lock expired; requeued'
                WHERE status = 'RUNNING' AND locked_at < ? AND attempts < ?
                """, firstRetryAt, secondRetryAt, staleBefore, maxAttempts);
    }

    public List<Row> findExpiredReadyJobs(int limit) {
        return jdbc.query("""
                SELECT * FROM export_job
                WHERE status = 'READY' AND expires_at <= now()
                ORDER BY expires_at ASC
                LIMIT ?
                """, MAPPER, limit);
    }

    public boolean markExpired(long jobId) {
        return jdbc.update("""
                UPDATE export_job
                SET status = 'EXPIRED'
                WHERE id = ? AND status = 'READY'
                """, jobId) == 1;
    }

    private static void appendFilters(
            StringBuilder sql,
            List<Object> params,
            String owner,
            String status,
            OffsetDateTime fromInclusive,
            OffsetDateTime toBound,
            boolean toExclusive) {
        sql.append(" AND owner = ?");
        params.add(owner);
        if (status != null) {
            sql.append(" AND status = ?");
            params.add(status);
        }
        if (fromInclusive != null) {
            sql.append(" AND created_at >= ?");
            params.add(fromInclusive);
        }
        if (toBound != null) {
            sql.append(toExclusive ? " AND created_at < ?" : " AND created_at <= ?");
            params.add(toBound);
        }
    }

    private static Row mapRow(ResultSet rs) throws SQLException {
        return new Row(
                rs.getLong("id"),
                rs.getLong("definition_id"),
                rs.getString("owner"),
                rs.getString("columns"),
                rs.getString("filters"),
                rs.getString("status"),
                rs.getInt("attempts"),
                rs.getObject("next_attempt_at", OffsetDateTime.class),
                rs.getObject("locked_at", OffsetDateTime.class),
                rs.getObject("row_count", Long.class),
                rs.getString("file_key"),
                rs.getObject("file_size", Long.class),
                rs.getObject("expires_at", OffsetDateTime.class),
                rs.getString("last_error"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("finished_at", OffsetDateTime.class)
        );
    }
}
