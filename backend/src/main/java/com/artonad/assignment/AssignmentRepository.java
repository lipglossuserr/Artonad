package com.artonad.assignment;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

@Repository
public class AssignmentRepository {

    public record IncidentLock(long id, String status, String type, Long reporterId) {}

    public record ResponderLock(long id, Long userId) {}

    private static final String SELECT_ASSIGNMENT = """
            SELECT a.assignment_id, a.incident_id, a.responder_id, r.user_id AS responder_user_id,
                   a.status, a.assigned_at, a.ack_deadline_at, a.acknowledged_at,
                   a.completed_at, a.overdue_at
            FROM assignment a
            JOIN responders r ON r.id = a.responder_id
            """;

    private final JdbcClient jdbc;

    public AssignmentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ---------- locks: always in this order: incident, responder, then the assignment row ----------

    public Optional<IncidentLock> lockIncident(long incidentId) {
        return jdbc.sql("SELECT id, status, type, reporter_id FROM incidents WHERE id = :id FOR UPDATE")
                .param("id", incidentId)
                .query((rs, n) -> new IncidentLock(rs.getLong("id"), rs.getString("status"),
                        rs.getString("type"), rs.getObject("reporter_id", Long.class)))
                .optional();
    }

    public Optional<ResponderLock> lockResponder(long responderId) {
        return jdbc.sql("SELECT id, user_id FROM responders WHERE id = :id FOR UPDATE")
                .param("id", responderId)
                .query((rs, n) -> new ResponderLock(rs.getLong("id"), rs.getObject("user_id", Long.class)))
                .optional();
    }

    /**
     * Phase 5: the third and last lock of the order. It re-reads the row under the lock, so the caller
     * decides on fresh state. FOR UPDATE OF a locks only the assignment row, not the responder it joins.
     */
    public Optional<AssignmentRow> lockAssignment(long assignmentId) {
        return jdbc.sql(SELECT_ASSIGNMENT + " WHERE a.assignment_id = :id FOR UPDATE OF a")
                .param("id", assignmentId).query(this::mapRow).optional();
    }

    // ---------- checks ----------

    public boolean incidentExists(long incidentId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM incidents WHERE id = :id)")
                .param("id", incidentId).query(Boolean.class).single();
    }

    public boolean hasActiveAssignmentForIncident(long incidentId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM assignment
                                       WHERE incident_id = :id AND assigned_role = 'LEAD' AND status IN %s)
                        """.formatted(AssignmentSql.ACTIVE))
                .param("id", incidentId).query(Boolean.class).single();
    }

    /** Phase 5: true while ANY assignment of the incident is still active (any role). */
    public boolean hasAnyActiveAssignment(long incidentId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM assignment WHERE incident_id = :id AND status IN %s)"
                        .formatted(AssignmentSql.ACTIVE))
                .param("id", incidentId).query(Boolean.class).single();
    }

    /** Phase 5: the responder record linked to a login account, if there is one. */
    public Optional<Long> responderIdOfUser(long userId) {
        return jdbc.sql("SELECT id FROM responders WHERE user_id = :userId")
                .param("userId", userId).query(Long.class).optional();
    }

    /** Acknowledgement timeout (minutes) of the incident's response rule. */
    public Optional<Integer> ackTimeoutMinutes(long incidentId) {
        return jdbc.sql("""
                        SELECT rule.ack_timeout_min
                        FROM incidents i
                        JOIN response_rule rule
                          ON rule.rule_id = COALESCE(i.rule_id,
                                 (SELECT x.rule_id FROM response_rule x WHERE x.incident_type = i.type AND x.is_active))
                        WHERE i.id = :id
                        """)
                .param("id", incidentId).query(Integer.class).optional();
    }

    // ---------- writes ----------

    /** assigned_at is now() and so is the start of the deadline: the same transaction clock, so exactly the timeout apart. */
    public long insert(long incidentId, long responderId, long assignedBy, int ackTimeoutMinutes) {
        return jdbc.sql("""
                        INSERT INTO assignment (incident_id, responder_id, assigned_by, ack_deadline_at)
                        VALUES (:incidentId, :responderId, :assignedBy, now() + (:timeout * INTERVAL '1 minute'))
                        RETURNING assignment_id
                        """)
                .param("incidentId", incidentId)
                .param("responderId", responderId)
                .param("assignedBy", assignedBy)
                .param("timeout", ackTimeoutMinutes)
                .query(Long.class)
                .single();
    }

    public void setIncidentStatus(long incidentId, String status) {
        jdbc.sql("UPDATE incidents SET status = :status WHERE id = :id")
                .param("status", status).param("id", incidentId).update();
    }

    // Phase 5 writes. Each one is guarded on the OLD status and returns the number of rows it changed,
    // so a stale write can never go through even if a lock were ever skipped.

    /** PENDING to ACCEPTED or DECLINED. The responder has answered, so acknowledged_at is now(). */
    public int recordDecision(long assignmentId, String newStatus) {
        return jdbc.sql("""
                        UPDATE assignment
                        SET status = :newStatus, acknowledged_at = now()
                        WHERE assignment_id = :id AND status = 'PENDING'
                        """)
                .param("newStatus", newStatus).param("id", assignmentId).update();
    }

    /** ACCEPTED to EN_ROUTE, or EN_ROUTE to ON_SCENE. */
    public int moveStatus(long assignmentId, String oldStatus, String newStatus) {
        return jdbc.sql("UPDATE assignment SET status = :newStatus WHERE assignment_id = :id AND status = :oldStatus")
                .param("newStatus", newStatus).param("oldStatus", oldStatus).param("id", assignmentId).update();
    }

    /** ON_SCENE to COMPLETED, stamping completed_at. */
    public int complete(long assignmentId) {
        return jdbc.sql("""
                        UPDATE assignment
                        SET status = 'COMPLETED', completed_at = now()
                        WHERE assignment_id = :id AND status = 'ON_SCENE'
                        """)
                .param("id", assignmentId).update();
    }

    /** RESOLVED and resolved_at are written together: chk_incidents_resolved_at in V6 demands it. */
    public void resolveIncident(long incidentId) {
        jdbc.sql("UPDATE incidents SET status = 'RESOLVED', resolved_at = now() WHERE id = :id")
                .param("id", incidentId).update();
    }

    /**
     * Phase 6: staff cancel any ACTIVE assignment (PENDING, ACCEPTED, EN_ROUTE or ON_SCENE).
     * Guarded on the active set, so a DECLINED, CANCELLED or COMPLETED row can never be touched.
     * The reason is stored trimmed; chk_assignment_cancel_reason in V6 refuses a blank one.
     */
    public int cancel(long assignmentId, String reason) {
        return jdbc.sql("""
                        UPDATE assignment
                        SET status = 'CANCELLED', cancellation_reason = :reason
                        WHERE assignment_id = :id AND status IN %s
                        """.formatted(AssignmentSql.ACTIVE))
                .param("reason", reason).param("id", assignmentId).update();
    }

    // ---------- reads ----------

    public Optional<AssignmentRow> findById(long id) {
        return jdbc.sql(SELECT_ASSIGNMENT + " WHERE a.assignment_id = :id")
                .param("id", id).query(this::mapRow).optional();
    }

    /** Newest first. */
    public List<AssignmentRow> findByIncident(long incidentId) {
        return jdbc.sql(SELECT_ASSIGNMENT + " WHERE a.incident_id = :id ORDER BY a.assigned_at DESC, a.assignment_id DESC")
                .param("id", incidentId).query(this::mapRow).list();
    }

    /** Phase 5: one responder's own assignments, newest first. */
    public List<AssignmentRow> findByResponder(long responderId) {
        return jdbc.sql(SELECT_ASSIGNMENT + " WHERE a.responder_id = :id ORDER BY a.assigned_at DESC, a.assignment_id DESC")
                .param("id", responderId).query(this::mapRow).list();
    }

    private AssignmentRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new AssignmentRow(
                rs.getLong("assignment_id"),
                rs.getLong("incident_id"),
                rs.getLong("responder_id"),
                rs.getObject("responder_user_id", Long.class),
                rs.getString("status"),
                instant(rs, "assigned_at"),
                instant(rs, "ack_deadline_at"),
                instant(rs, "acknowledged_at"),
                instant(rs, "completed_at"),
                instant(rs, "overdue_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant().truncatedTo(ChronoUnit.SECONDS);
    }
}