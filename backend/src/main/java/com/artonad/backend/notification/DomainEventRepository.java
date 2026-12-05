package com.artonad.backend.notification;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class DomainEventRepository {

    private final JdbcClient jdbc;

    public DomainEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<DomainEvent> lockNextEvent() {

        return jdbc.sql("""
            SELECT e.event_id, e.type, e.incident_id, e.assignment_id,
                   e.payload::text AS payload
            FROM domain_event e
            LEFT JOIN notification_event_retry r
                ON r.event_id = e.event_id
            WHERE e.processed_at IS NULL
              AND r.dead_lettered_at IS NULL
              AND (
                  r.next_retry_at IS NULL
                  OR r.next_retry_at <= CURRENT_TIMESTAMP
              )
            ORDER BY e.event_id
            LIMIT 1
            FOR UPDATE OF e SKIP LOCKED
            """)
            .query((rs, rowNum) -> new DomainEvent(
                rs.getLong("event_id"),
                rs.getString("type"),
                rs.getLong("incident_id"),
                rs.getObject("assignment_id", Long.class),
                rs.getString("payload")
            ))
            .optional();
    }

    public List<Long> findStaffRecipients() {

        return jdbc.sql("""
            SELECT user_id
            FROM app_user
            WHERE role IN ('ADMIN', 'COORDINATOR')
            ORDER BY user_id
            """)
            .query(Long.class)
            .list();
    }

    public void createNotification(
            DomainEvent event,
            Long recipientId,
            String message) {

        jdbc.sql("""
            INSERT INTO notification (
                event_id,
                incident_id,
                recipient_user_id,
                type,
                message,
                delivery_status,
                sent_at
            )
            VALUES (
                :eventId,
                :incidentId,
                :recipientId,
                :type,
                :message,
                'SENT',
                CURRENT_TIMESTAMP
            )
            ON CONFLICT (event_id, recipient_user_id)
            DO NOTHING
            """)
            .param("eventId", event.eventId())
            .param("incidentId", event.incidentId())
            .param("recipientId", recipientId)
            .param("type", event.type())
            .param("message", message)
            .update();
    }

    public void markProcessed(Long eventId) {

        jdbc.sql("""
            UPDATE domain_event
            SET processed_at = CURRENT_TIMESTAMP
            WHERE event_id = :eventId
              AND processed_at IS NULL
            """)
            .param("eventId", eventId)
            .update();
    }
}