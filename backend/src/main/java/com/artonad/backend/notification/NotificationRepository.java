package com.artonad.backend.notification;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class NotificationRepository {

    private final JdbcClient jdbc;

    public NotificationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static final String SELECT_SQL = """
        SELECT n.notification_id,
               n.type,
               n.incident_id,
               e.assignment_id,
               n.message,
               (n.read_at IS NOT NULL) AS is_read,
               n.created_at
        FROM notification n
        JOIN domain_event e
          ON e.event_id = n.event_id
        """;

    private static final RowMapper<NotificationResponse> MAPPER =
            (rs, rowNum) -> new NotificationResponse(
                    rs.getLong("notification_id"),
                    rs.getString("type"),
                    rs.getObject("incident_id", Long.class),
                    rs.getObject("assignment_id", Long.class),
                    rs.getString("message"),
                    rs.getBoolean("is_read"),
                    rs.getObject(
                            "created_at",
                            OffsetDateTime.class
                    ).toInstant()
            );

    public List<NotificationResponse> findByRecipient(Long userId) {

        return jdbc.sql(SELECT_SQL + """
            WHERE n.recipient_user_id = :userId
            ORDER BY n.created_at DESC,
                     n.notification_id DESC
            """)
            .param("userId", userId)
            .query(MAPPER)
            .list();
    }

    public Optional<NotificationResponse> findOwned(
            Long id, Long userId) {

        return jdbc.sql(SELECT_SQL + """
            WHERE n.notification_id = :id
              AND n.recipient_user_id = :userId
            """)
            .param("id", id)
            .param("userId", userId)
            .query(MAPPER)
            .optional();
    }

    public int markRead(Long id, Long userId) {

        return jdbc.sql("""
            UPDATE notification
            SET read_at = COALESCE(read_at, CURRENT_TIMESTAMP)
            WHERE notification_id = :id
              AND recipient_user_id = :userId
            """)
            .param("id", id)
            .param("userId", userId)
            .update();
    }
}