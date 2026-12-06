
package com.artonad.backend.analytics;

import com.artonad.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AnalyticsIntegrationTest {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private AnalyticsService analyticsService;

    private OffsetDateTime from;
    private OffsetDateTime to;
    private long assignedBy;

    @BeforeEach
    void setUp() {
        jdbc.sql("""
                TRUNCATE assignment, incidents, responders, app_user
                RESTART IDENTITY CASCADE
                """).update();

        from = OffsetDateTime.of(
                2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC
        );

        to = OffsetDateTime.of(
                2026, 1, 8, 0, 0, 0, 0, ZoneOffset.UTC
        );

        assignedBy = jdbc.sql("""
                INSERT INTO app_user
                    (name, username, password_hash, role)
                VALUES
                    ('Analytics Admin', 'analytics_admin',
                     'test-hash', 'ADMIN')
                RETURNING user_id
                """)
                .query(Long.class)
                .single();
    }

    @Test
    void summaryShouldCountEachIncidentOnlyOnceDespiteMultipleAssignments() {

        long responder1 = insertResponder("Responder One");
        long responder2 = insertResponder("Responder Two");

        long incident1 = insertIncident(
                "FIRE", "HIGH", "RESOLVED",
                from.plusDays(1)
        );

        long incident2 = insertIncident(
                "DROWNING", "MEDIUM", "ASSIGNED",
                from.plusDays(2)
        );

        // Two assignments belong to the same incident.
        insertAssignment(
                incident1, responder1, "COMPLETED",
                from.plusDays(1), from.plusDays(1).plusMinutes(10)
        );

        insertAssignment(
                incident1, responder2, "COMPLETED",
                from.plusDays(1).plusHours(1),
                from.plusDays(1).plusHours(1).plusMinutes(20)
        );

        insertAssignment(
                incident2, responder1, "PENDING",
                from.plusDays(2), null
        );

        Map<String, Object> summary =
                analyticsService.getSummary(from, to);

        assertEquals(2L, summary.get("totalIncidents"));
        assertEquals(2L, summary.get("totalReports"));
        assertEquals(1L, summary.get("openIncidents"));
        assertEquals(1L, summary.get("resolvedIncidents"));

        assertEquals(
                2,
                ((List<?>) summary.get("byType")).size()
        );

        assertEquals(
                2,
                ((List<?>) summary.get("bySeverity")).size()
        );
    }

    @Test
    void averageAcknowledgmentTimeShouldUseAssignmentsInDateRange() {

        long responder = insertResponder("Responder One");

        long incident1 = insertIncident(
                "FIRE", "HIGH", "RESOLVED",
                from.plusDays(1)
        );

        long incident2 = insertIncident(
                "DROWNING", "MEDIUM", "RESOLVED",
                from.plusDays(2)
        );

        long incident3 = insertIncident(
                "FIRE", "LOW", "RESOLVED",
                from.plusDays(3)
        );

        // 10 minutes: included.
        insertAssignment(
                incident1, responder, "COMPLETED",
                from.plusDays(1),
                from.plusDays(1).plusMinutes(10)
        );

        // 20 minutes: included.
        insertAssignment(
                incident2, responder, "COMPLETED",
                from.plusDays(2),
                from.plusDays(2).plusMinutes(20)
        );

        // Outside the range: excluded from the average.
        insertAssignment(
                incident3, responder, "COMPLETED",
                to.plusDays(1),
                to.plusDays(1).plusMinutes(100)
        );

        Map<String, Object> summary =
                analyticsService.getSummary(from, to);

        assertEquals(
                15.0,
                (Double) summary.get("avgAckMinutes"),
                0.001
        );
    }

    @Test
    void responderWorkloadShouldRespectDateRangeAndKeepUnassignedResponders() {

        long responder1 = insertResponder("Responder One");
        long responder2 = insertResponder("Responder Two");
        long responder3 = insertResponder("Responder Three");

        long incident1 = insertIncident(
                "FIRE", "HIGH", "RESOLVED",
                from.plusDays(1)
        );

        long incident2 = insertIncident(
                "DROWNING", "MEDIUM", "RESOLVED",
                from.plusDays(2)
        );

        long incident3 = insertIncident(
                "FIRE", "LOW", "RESOLVED",
                from.plusDays(3)
        );

        // Responder One: two completed assignments inside the range.
        insertAssignment(
                incident1, responder1, "COMPLETED",
                from.plusDays(1), from.plusDays(1).plusMinutes(5)
        );

        insertAssignment(
                incident2, responder1, "COMPLETED",
                from.plusDays(2), from.plusDays(2).plusMinutes(5)
        );

        // Responder Two: one active assignment inside the range.
        insertAssignment(
                incident3, responder2, "PENDING",
                from.plusDays(3), null
        );

        // Responder Three intentionally has no assignments.

        List<Map<String, Object>> workload =
                analyticsService.getResponderWorkload(from, to);

        assertEquals(3, workload.size());

        Map<String, Object> first =
                findResponder(workload, "Responder One");

        assertEquals(2L, first.get("assignedCount"));
        assertEquals(2L, first.get("completedCount"));

        Map<String, Object> second =
                findResponder(workload, "Responder Two");

        assertEquals(1L, second.get("assignedCount"));
        assertEquals(0L, second.get("completedCount"));
        assertEquals(1L, second.get("activeCount"));

        Map<String, Object> third =
                findResponder(workload, "Responder Three");

        assertEquals(0L, third.get("assignedCount"));
        assertEquals(0L, third.get("completedCount"));
        assertEquals(0L, third.get("activeCount"));
    }

    private long insertResponder(String name) {
        return jdbc.sql("""
                INSERT INTO responders
                    (name, role, available, lat, lng)
                VALUES
                    (:name, 'LIFEGUARD', TRUE, 21.4272, 92.0058)
                RETURNING id
                """)
                .param("name", name)
                .query(Long.class)
                .single();
    }

    private long insertIncident(
            String type,
            String severity,
            String status,
            OffsetDateTime createdAt) {

        return jdbc.sql("""
                INSERT INTO incidents
                    (type, severity, people_count, lat, lng,
                     status, created_at)
                VALUES
                    (:type, :severity, 1, 21.4272, 92.0058,
                     :status, :createdAt)
                RETURNING id
                """)
                .param("type", type)
                .param("severity", severity)
                .param("status", status)
                .param("createdAt", createdAt)
                .query(Long.class)
                .single();
    }

    private void insertAssignment(
            long incidentId,
            long responderId,
            String status,
            OffsetDateTime assignedAt,
            OffsetDateTime acknowledgedAt) {

        jdbc.sql("""
                INSERT INTO assignment
                    (incident_id, responder_id, assigned_by,
                     status, assigned_at, ack_deadline_at,
                     acknowledged_at, completed_at)
                VALUES
                    (:incidentId, :responderId, :assignedBy,
                     :status, :assignedAt, :deadline,
                     :acknowledgedAt, :completedAt)
                """)
                .param("incidentId", incidentId)
                .param("responderId", responderId)
                .param("assignedBy", assignedBy)
                .param("status", status)
                .param("assignedAt", assignedAt)
                .param("deadline", assignedAt.plusHours(1))
                .param("acknowledgedAt", acknowledgedAt)
                .param(
                        "completedAt",
                        "COMPLETED".equals(status)
                                ? assignedAt.plusHours(2)
                                : null
                )
                .update();
    }

    private Map<String, Object> findResponder(
            List<Map<String, Object>> workload,
            String name) {

        return workload.stream()
                .filter(row -> name.equals(row.get("name")))
                .findFirst()
                .orElseThrow(
                        () -> new AssertionError(
                                "Responder not found: " + name
                        )
                );
    }
}
