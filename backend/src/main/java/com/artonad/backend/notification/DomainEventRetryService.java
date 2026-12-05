package com.artonad.backend.notification;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DomainEventRetryService {

    private final JdbcClient jdbc;

    public DomainEventRetryService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void recordFailure(Long eventId) {

        boolean pending = jdbc.sql("""
            SELECT event_id
            FROM domain_event
            WHERE event_id = :id
              AND processed_at IS NULL
            FOR UPDATE
            """)
            .param("id", eventId)
            .query(Long.class)
            .optional()
            .isPresent();

        if (!pending) {
            return;
        }

        jdbc.sql("""
            INSERT INTO notification_event_retry (
                event_id,
                failure_count,
                next_retry_at
            )
            VALUES (
                :id,
                1,
                CURRENT_TIMESTAMP + INTERVAL '30 seconds'
            )
            ON CONFLICT (event_id)
            DO UPDATE SET
                failure_count =
                    notification_event_retry.failure_count + 1,

                next_retry_at =
                    CURRENT_TIMESTAMP + INTERVAL '30 seconds',

                dead_lettered_at = CASE
                    WHEN notification_event_retry.failure_count + 1 >= 5
                    THEN CURRENT_TIMESTAMP
                    ELSE NULL
                END,

                updated_at = CURRENT_TIMESTAMP

            WHERE notification_event_retry.dead_lettered_at IS NULL
              AND notification_event_retry.next_retry_at
                    <= CURRENT_TIMESTAMP
            """)
            .param("id", eventId)
            .update();
    }
}
