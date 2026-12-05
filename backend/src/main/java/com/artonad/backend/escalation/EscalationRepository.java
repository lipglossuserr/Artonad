package com.artonad.backend.escalation;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class EscalationRepository {

    private final JdbcClient jdbc;

    public EscalationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record AssignmentReference(
        Long incidentId,
        Long responderId
    ) {}

    public List<Long> findOverdueCandidates() {

        return jdbc.sql("""
            SELECT assignment_id
            FROM assignment
            WHERE status = 'PENDING'
              AND overdue_at IS NULL
              AND ack_deadline_at <= CURRENT_TIMESTAMP
            ORDER BY ack_deadline_at, assignment_id
            LIMIT 50
            """)
            .query(Long.class)
            .list();
    }

    public Optional<AssignmentReference> findAssignment(
            Long assignmentId) {

        return jdbc.sql("""
            SELECT incident_id, responder_id
            FROM assignment
            WHERE assignment_id = :id
            """)
            .param("id", assignmentId)
            .query((rs, rowNum) ->
                new AssignmentReference(
                    rs.getLong("incident_id"),
                    rs.getLong("responder_id")
                ))
            .optional();
    }

    public Optional<String> lockIncident(Long incidentId) {

        return jdbc.sql("""
            SELECT status
            FROM incidents
            WHERE id = :id
            FOR UPDATE
            """)
            .param("id", incidentId)
            .query(String.class)
            .optional();
    }

    public boolean lockResponder(Long responderId) {

        return jdbc.sql("""
            SELECT id
            FROM responders
            WHERE id = :id
            FOR UPDATE
            """)
            .param("id", responderId)
            .query(Long.class)
            .optional()
            .isPresent();
    }

    public boolean claimOverdue(
            Long assignmentId,
            AssignmentReference reference) {

        return jdbc.sql("""
            UPDATE assignment
            SET overdue_at = CURRENT_TIMESTAMP
            WHERE assignment_id = :id
              AND incident_id = :incidentId
              AND responder_id = :responderId
              AND status = 'PENDING'
              AND overdue_at IS NULL
              AND ack_deadline_at <= CURRENT_TIMESTAMP
            """)
            .param("id", assignmentId)
            .param("incidentId", reference.incidentId())
            .param("responderId", reference.responderId())
            .update() == 1;
    }

    public void insertEscalation(Long assignmentId) {

        jdbc.sql("""
            INSERT INTO escalation (
                assignment_id,
                level,
                reason
            )
            VALUES (
                :id,
                1,
                'Acknowledgement deadline exceeded'
            )
            """)
            .param("id", assignmentId)
            .update();
    }

    public void insertAudit(
            Long incidentId,
            Long assignmentId,
            String incidentStatus) {

        jdbc.sql("""
            INSERT INTO incident_log (
                incident_id,
                user_id,
                action,
                details
            )
            VALUES (
                :incidentId,
                NULL,
                'ACK_OVERDUE',
                jsonb_build_object(
                    'assignmentId', CAST(:assignmentId AS BIGINT),
                    'fromStatus', CAST(:incidentStatus AS TEXT),
                    'toStatus', CAST(:incidentStatus AS TEXT),
                    'reason', 'Acknowledgement deadline exceeded'
                )
            )
            """)
            .param("incidentId", incidentId)
            .param("assignmentId", assignmentId)
            .param("incidentStatus", incidentStatus)
            .update();
    }

    public void insertDomainEvent(
            Long incidentId,
            Long assignmentId) {

        int inserted = jdbc.sql("""
            INSERT INTO domain_event (
                type,
                incident_id,
                assignment_id,
                actor_user_id,
                payload
            )
            SELECT
                'ACK_OVERDUE',
                a.incident_id,
                a.assignment_id,
                NULL,
                jsonb_build_object(
                    'assignmentStatus', a.status,
                    'incidentStatus', i.status,
                    'assigneeUserId', r.user_id,
                    'reporterUserId', i.reporter_id,
                    'level', 1,
                    'reason', 'Acknowledgement deadline exceeded'
                )
            FROM assignment a
            JOIN incidents i
                ON i.id = a.incident_id
            JOIN responders r
                ON r.id = a.responder_id
            WHERE a.assignment_id = :assignmentId
              AND a.incident_id = :incidentId
            """)
            .param("incidentId", incidentId)
            .param("assignmentId", assignmentId)
            .update();

        if (inserted != 1) {
            throw new IllegalStateException(
                "Could not create overdue event"
            );
        }
    }
}
