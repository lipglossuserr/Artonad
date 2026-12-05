package com.artonad.responder;

import com.artonad.assignment.AssignmentSql;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public class ResponderProfileRepository {

    public record AccountRow(String name, String role) {}

    private static final String SELECT_ROW = """
            SELECT r.id, r.user_id, r.name, r.role, r.team_name,
                   r.available AS preference, r.lat, r.lng, r.location_updated_at,
                   EXISTS (SELECT 1 FROM assignment a
                           WHERE a.responder_id = r.id AND a.status IN %s) AS busy,
                   COALESCE((SELECT array_agg(c.capability_code ORDER BY c.capability_code)
                             FROM responder_capability c WHERE c.responder_id = r.id),
                            '{}'::varchar[]) AS capability_codes
            FROM responders r
            """.formatted(AssignmentSql.ACTIVE);

    private final JdbcClient jdbc;

    public ResponderProfileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ResponderRow> findById(long id) {
        return jdbc.sql(SELECT_ROW + " WHERE r.id = :id")
                .param("id", id).query(this::mapRow).optional();
    }

    public Optional<ResponderRow> findByUserId(long userId) {
        return jdbc.sql(SELECT_ROW + " WHERE r.user_id = :userId")
                .param("userId", userId).query(this::mapRow).optional();
    }

    public List<ResponderRow> findAll() {
        return jdbc.sql(SELECT_ROW + " ORDER BY r.id").query(this::mapRow).list();
    }

    public Optional<AccountRow> findAccount(long userId) {
        return jdbc.sql("SELECT name, role FROM app_user WHERE user_id = :id")
                .param("id", userId)
                .query((rs, n) -> new AccountRow(rs.getString("name"), rs.getString("role")))
                .optional();
    }

    public boolean existsByUserId(long userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM responders WHERE user_id = :u)")
                .param("u", userId).query(Boolean.class).single();
    }

    public long insertResponder(String name, String role, long userId, String teamName, double lat, double lng) {
        return jdbc.sql("""
                        INSERT INTO responders (name, role, available, lat, lng, user_id, team_name, location_updated_at)
                        VALUES (:name, :role, TRUE, :lat, :lng, :userId, :teamName, now())
                        RETURNING id
                        """)
                .param("name", name)
                .param("role", role)
                .param("lat", lat)
                .param("lng", lng)
                .param("userId", userId)
                .param("teamName", teamName, Types.VARCHAR)      // may be null
                .query(Long.class)
                .single();
    }

    public void insertCapabilities(long responderId, Collection<String> codes) {
        for (String code : codes) {
            jdbc.sql("INSERT INTO responder_capability (responder_id, capability_code) VALUES (:r, :c)")
                    .param("r", responderId).param("c", code).update();
        }
    }

    /** Row lock: dispatch (Phase 4) locks the same row, so the two can never interleave. */
    public void lockResponder(long id) {
        jdbc.sql("SELECT id FROM responders WHERE id = :id FOR UPDATE")
                .param("id", id).query(Long.class).single();
    }

    public boolean hasActiveAssignment(long responderId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM assignment WHERE responder_id = :id AND status IN %s)"
                        .formatted(AssignmentSql.ACTIVE))
                .param("id", responderId).query(Boolean.class).single();
    }

    public void updateAvailability(long id, boolean available) {
        jdbc.sql("UPDATE responders SET available = :a WHERE id = :id")
                .param("a", available).param("id", id).update();
    }

    /** Only lat and lng are written; the generated geography column follows by itself. */
    public void updateLocation(long id, double lat, double lng) {
        jdbc.sql("UPDATE responders SET lat = :lat, lng = :lng, location_updated_at = now() WHERE id = :id")
                .param("lat", lat).param("lng", lng).param("id", id).update();
    }

    private ResponderRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        String[] codes = (String[]) rs.getArray("capability_codes").getArray();
        OffsetDateTime updated = rs.getObject("location_updated_at", OffsetDateTime.class);
        return new ResponderRow(
                rs.getLong("id"),
                rs.getObject("user_id", Long.class),
                rs.getString("name"),
                rs.getString("role"),
                rs.getString("team_name"),
                List.of(codes),
                rs.getBoolean("preference"),
                rs.getBoolean("busy"),
                rs.getDouble("lat"),
                rs.getDouble("lng"),
                updated == null ? null : updated.toInstant().truncatedTo(ChronoUnit.SECONDS));
    }
}