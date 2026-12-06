
package com.artonad.backend.analytics;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Repository
public class AnalyticsRepository {

    private final JdbcClient jdbcClient;

    public AnalyticsRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    // 1. Total incidents, open incidents and resolved incidents
    public Map<String, Object> getIncidentCounts(
            OffsetDateTime from,
            OffsetDateTime to) {

        return jdbcClient.sql("""
                SELECT
                    COUNT(*) AS total_incidents,
                    COUNT(*) FILTER (
                        WHERE status <> 'RESOLVED'
                    ) AS open_incidents,
                    COUNT(*) FILTER (
                        WHERE status = 'RESOLVED'
                    ) AS resolved_incidents
                FROM v_incident_summary
                WHERE created_at >= :from
                  AND created_at < :to
                """)
                .param("from", from)
                .param("to", to)
                .query((rs, rowNum) -> Map.<String, Object>of(
                        "total_incidents",
                        rs.getLong("total_incidents"),
                        "open_incidents",
                        rs.getLong("open_incidents"),
                        "resolved_incidents",
                        rs.getLong("resolved_incidents")
                ))
                .single();
    }

    // 2. Average acknowledgment time in minutes
    public Double getAverageAckMinutes(
            OffsetDateTime from,
            OffsetDateTime to) {

        return jdbcClient.sql("""
                SELECT AVG(
                    EXTRACT(
                        EPOCH FROM (acknowledged_at - assigned_at)
                    ) / 60.0
                ) AS avg_ack_minutes
                FROM v_responder_workload
                WHERE acknowledged_at IS NOT NULL
                  AND assigned_at >= :from
                  AND assigned_at < :to
                """)
                .param("from", from)
                .param("to", to)
                .query((rs, rowNum) -> {
                    BigDecimal value =
                            rs.getBigDecimal("avg_ack_minutes");

                    return value == null ? null : value.doubleValue();
                })
                .optional()
                .orElse(null);
    }

    // 3. Incident breakdown by type
    public List<Map<String, Object>> getIncidentsByType(
            OffsetDateTime from,
            OffsetDateTime to) {

        return jdbcClient.sql("""
                SELECT
                    incident_type AS type,
                    COUNT(*) AS count
                FROM v_incident_summary
                WHERE created_at >= :from
                  AND created_at < :to
                GROUP BY incident_type
                ORDER BY incident_type
                """)
                .param("from", from)
                .param("to", to)
                .query((rs, rowNum) -> Map.<String, Object>of(
                        "type", rs.getString("type"),
                        "count", rs.getLong("count")
                ))
                .list();
    }

    // 4. Incident breakdown by severity
    public List<Map<String, Object>> getIncidentsBySeverity(
            OffsetDateTime from,
            OffsetDateTime to) {

        return jdbcClient.sql("""
                SELECT
                    severity,
                    COUNT(*) AS count
                FROM v_incident_summary
                WHERE created_at >= :from
                  AND created_at < :to
                GROUP BY severity
                ORDER BY severity
                """)
                .param("from", from)
                .param("to", to)
                .query((rs, rowNum) -> Map.<String, Object>of(
                        "severity", rs.getString("severity"),
                        "count", rs.getLong("count")
                ))
                .list();
    }

    // 5. Workload statistics for each responder
    public List<Map<String, Object>> getResponderWorkload(
            OffsetDateTime from,
            OffsetDateTime to) {

        return jdbcClient.sql("""
                SELECT
                    responder_id,
                    responder_name,
                    COUNT(assignment_id) FILTER (
                        WHERE assigned_at >= :from
                          AND assigned_at < :to
                    ) AS assigned_count,
                    COUNT(assignment_id) FILTER (
                        WHERE assignment_status = 'COMPLETED'
                          AND assigned_at >= :from
                          AND assigned_at < :to
                    ) AS completed_count,
                    MAX(active_count) AS active_count
                FROM v_responder_workload
                GROUP BY responder_id, responder_name
                ORDER BY responder_name, responder_id
                """)
                .param("from", from)
                .param("to", to)
                .query((rs, rowNum) -> Map.<String, Object>of(
                        "responderId", rs.getLong("responder_id"),
                        "name", rs.getString("responder_name"),
                        "assignedCount", rs.getLong("assigned_count"),
                        "completedCount", rs.getLong("completed_count"),
                        "activeCount", rs.getLong("active_count")
                ))
                .list();
    }
}
