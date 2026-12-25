package com.artonad.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes the two durable records of every domain change. Call it INSIDE the same transaction as the
 * change itself, so an assignment can never exist without its audit row and its outbox event.
 */
@Component
public class AuditWriter {

    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public AuditWriter(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** Append-only history. details should hold fromStatus, toStatus, assignmentId (and reason if any). */
    public void log(long incidentId, Long userId, String action, Map<String, Object> details) {
        jdbc.sql("""
                        INSERT INTO incident_log (incident_id, user_id, action, details)
                        VALUES (:incidentId, :userId, :action, CAST(:details AS jsonb))
                        """)
                .param("incidentId", incidentId)
                .param("userId", userId, Types.BIGINT)
                .param("action", action)
                .param("details", json(details))
                .update();
    }

    /** Outbox: Dev2's worker reads unprocessed rows after commit. Never put locations or victim details here. */
    public void event(String type, long incidentId, Long assignmentId, Long actorUserId, Map<String, Object> payload) {
        jdbc.sql("""
                        INSERT INTO domain_event (type, incident_id, assignment_id, actor_user_id, payload)
                        VALUES (:type, :incidentId, :assignmentId, :actor, CAST(:payload AS jsonb))
                        """)
                .param("type", type)
                .param("incidentId", incidentId)
                .param("assignmentId", assignmentId, Types.BIGINT)
                .param("actor", actorUserId, Types.BIGINT)
                .param("payload", json(payload))
                .update();
    }

    /** fields("a", 1, "b", null) keeps insertion order and allows null values (Map.of does not). */
    public static Map<String, Object> fields(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    private String json(Map<String, Object> map) {
        try {
            return mapper.writeValueAsString(map);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise audit data", e);
        }
    }
}