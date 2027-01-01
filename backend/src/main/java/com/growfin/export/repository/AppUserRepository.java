package com.growfin.export.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class AppUserRepository {

    public record Row(
            long id,
            String username,
            String passwordHash,
            String role,
            OffsetDateTime createdAt
    ) {
    }

    private static final RowMapper<Row> MAPPER = (rs, n) -> new Row(
            rs.getLong("id"),
            rs.getString("username"),
            rs.getString("password_hash"),
            rs.getString("role"),
            rs.getObject("created_at", OffsetDateTime.class)
    );

    private final JdbcTemplate jdbc;

    public AppUserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Row> findByUsername(String username) {
        return jdbc.query("SELECT * FROM app_user WHERE username = ?", MAPPER, username)
                .stream()
                .findFirst();
    }

    public List<Row> listAll() {
        return jdbc.query("SELECT * FROM app_user ORDER BY created_at DESC, id DESC", MAPPER);
    }

    public Row insert(String username, String passwordHash, String role) {
        return jdbc.queryForObject("""
                INSERT INTO app_user (username, password_hash, role)
                VALUES (?, ?, ?)
                RETURNING *
                """, MAPPER, username, passwordHash, role);
    }

    public void upsert(String username, String passwordHash, String role) {
        jdbc.update("""
                INSERT INTO app_user (username, password_hash, role)
                VALUES (?, ?, ?)
                ON CONFLICT (username) DO UPDATE
                SET password_hash = EXCLUDED.password_hash,
                    role = EXCLUDED.role
                """, username, passwordHash, role);
    }

    public boolean deleteByUsername(String username) {
        return jdbc.update("DELETE FROM app_user WHERE username = ?", username) == 1;
    }
}
