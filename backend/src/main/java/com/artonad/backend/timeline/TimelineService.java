package com.artonad.backend.timeline;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;

@Service
public class TimelineService {

    private final JdbcClient jdbc;

    public TimelineService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<AuditEventResponse> getTimeline(Long incidentId) {

        boolean exists = jdbc.sql("""
            SELECT EXISTS (
                SELECT 1 FROM incidents WHERE id = :id
            )
            """)
            .param("id", incidentId)
            .query(Boolean.class)
            .single();

        if (!exists) {
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Incident not found"
            );
        }

        return jdbc.sql("""
            SELECT log_id,
                   incident_id,
                   user_id,
                   action,
                   details ->> 'fromStatus' AS from_status,
                   details ->> 'toStatus' AS to_status,
                   logged_at
            FROM incident_log
            WHERE incident_id = :id
            ORDER BY logged_at ASC, log_id ASC
            """)
            .param("id", incidentId)
            .query((rs, rowNum) -> new AuditEventResponse(
                rs.getLong("log_id"),
                rs.getLong("incident_id"),
                rs.getObject("user_id", Long.class),
                rs.getString("action"),
                rs.getString("from_status"),
                rs.getString("to_status"),
                rs.getObject(
                    "logged_at",
                    OffsetDateTime.class
                ).toInstant()
            ))
            .list();
    }
}