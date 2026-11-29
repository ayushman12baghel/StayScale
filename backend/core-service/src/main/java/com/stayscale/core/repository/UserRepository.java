package com.stayscale.core.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class UserRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public UserRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRow> findByEmailIgnoreCase(String email) {
        String sql = """
                SELECT id, email, full_name, password_hash, role, created_at
                FROM users
                WHERE LOWER(email) = LOWER(:email)
                LIMIT 1
                """;
        return jdbc.query(sql, new MapSqlParameterSource("email", email), (rs, rowNum) -> mapRow(rs))
                .stream()
                .findFirst();
    }

    public Optional<UserRow> findById(String id) {
        String sql = """
                SELECT id, email, full_name, password_hash, role, created_at
                FROM users
                WHERE id = :id
                LIMIT 1
                """;
        return jdbc.query(sql, new MapSqlParameterSource("id", id), (rs, rowNum) -> mapRow(rs))
                .stream()
                .findFirst();
    }

    public List<UserRow> findByIdsOrdered(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        String sql = """
                SELECT id, email, full_name, password_hash, role, created_at
                FROM users
                WHERE id IN (:ids)
                ORDER BY id ASC
                """;
        return jdbc.query(sql, new MapSqlParameterSource("ids", ids), (rs, rowNum) -> mapRow(rs));
    }

    public boolean existsByEmailIgnoreCase(String email) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM users WHERE LOWER(email) = LOWER(:email)",
                new MapSqlParameterSource("email", email),
                Long.class
        );
        return count != null && count > 0;
    }

    public UserRow insertUser(String id, String email, String fullName, String passwordHash, String role) {
        jdbc.update("""
                INSERT INTO users (id, email, full_name, password_hash, role)
                VALUES (:id, :email, :fullName, :passwordHash, :role)
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("email", email)
                .addValue("fullName", fullName)
                .addValue("passwordHash", passwordHash)
                .addValue("role", role));
        return findById(id).orElseThrow();
    }

    public void seedUserIfMissing(String id, String email, String fullName, String passwordHash, String role) {
        jdbc.update("""
                INSERT INTO users (id, email, full_name, password_hash, role)
                VALUES (:id, :email, :fullName, :passwordHash, :role)
                ON CONFLICT DO NOTHING
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("email", email)
                .addValue("fullName", fullName)
                .addValue("passwordHash", passwordHash)
                .addValue("role", role));
    }

    private UserRow mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        OffsetDateTime created = rs.getObject("created_at", OffsetDateTime.class);
        return new UserRow(
                rs.getString("id"),
                rs.getString("email"),
                rs.getString("full_name"),
                rs.getString("password_hash"),
                rs.getString("role"),
                created != null ? created.toInstant() : Instant.now()
        );
    }

    public record UserRow(
            String id,
            String email,
            String fullName,
            String passwordHash,
            String role,
            Instant createdAt
    ) {}
}
