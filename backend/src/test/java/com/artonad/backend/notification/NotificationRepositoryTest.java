package com.artonad.backend.notification;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class NotificationRepositoryTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(
                DockerImageName.parse("postgis/postgis:18-3.6")
                    .asCompatibleSubstituteFor("postgres")
            );

    static JdbcClient jdbc;
    static NotificationRepository repository;

    @BeforeAll
    static void initializeDatabase() {

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(
                    postgres.getJdbcUrl(),
                    postgres.getUsername(),
                    postgres.getPassword()
                );

        ResourceDatabasePopulator scripts =
                new ResourceDatabasePopulator();

        scripts.addScripts(
            new ClassPathResource(
                "db/migration/V1__init_schema.sql"),
            new ClassPathResource(
                "db/migration/V2__users.sql"),
            new ClassPathResource(
                "db/migration/V3__seed_demo_users.sql"),
            new ClassPathResource(
                "db/migration/V4__seed_demo_admin.sql"),
            new ClassPathResource(
                "db/migration/V5__roles_and_response_rules.sql"),
            new ClassPathResource(
                "fixtures/dev2_domain_fixture.sql"),
            new ClassPathResource(
                "db/migration/V7__notifications_and_escalation.sql")
        );

        scripts.execute(dataSource);

        jdbc = JdbcClient.create(dataSource);
        repository = new NotificationRepository(jdbc);
    }

    @BeforeEach
    void prepareNotifications() {

        jdbc.sql("DELETE FROM notification").update();
        jdbc.sql("DELETE FROM escalation").update();

        jdbc.sql("""
            INSERT INTO notification
                (notification_id, event_id, incident_id,
                 recipient_user_id, type, message,
                 delivery_status, sent_at)
            VALUES
                (101, 10001, 10001, 10001,
                 'ASSIGNMENT_CREATED', 'New assignment',
                 'SENT', CURRENT_TIMESTAMP),
                (102, 10001, 10001, 10002,
                 'ASSIGNMENT_CREATED', 'Assignment created',
                 'SENT', CURRENT_TIMESTAMP)
            """).update();
    }

    @Test
    void retrievesOnlyOwnedNotifications() {

        var notifications =
                repository.findByRecipient(10001L);

        assertEquals(1, notifications.size());
        assertEquals(101L, notifications.get(0).id());
        assertEquals(10001L,
                notifications.get(0).assignmentId());

        assertFalse(notifications.get(0).read());
    }

    @Test
    void returnsEmptyListForNoNotifications() {

        assertTrue(
            repository.findByRecipient(99999L).isEmpty()
        );
    }

    @Test
    void marksOwnedNotificationAsRead() {

        assertEquals(
            1,
            repository.markRead(101L, 10001L)
        );

        assertTrue(
            repository.findOwned(101L, 10001L)
                .orElseThrow().read()
        );
    }

    @Test
    void preventsReadingAnotherUsersNotification() {

        assertEquals(
            0,
            repository.markRead(101L, 10002L)
        );

        assertTrue(
            repository.findOwned(101L, 10002L)
                .isEmpty()
        );

        assertFalse(
            repository.findOwned(101L, 10001L)
                .orElseThrow().read()
        );
    }

    @Test
    void repeatedReadPreservesTimestamp() {

        repository.markRead(101L, 10001L);

        OffsetDateTime firstRead = jdbc.sql("""
            SELECT read_at FROM notification
            WHERE notification_id = 101
            """)
            .query(OffsetDateTime.class)
            .single();

        repository.markRead(101L, 10001L);

        OffsetDateTime secondRead = jdbc.sql("""
            SELECT read_at FROM notification
            WHERE notification_id = 101
            """)
            .query(OffsetDateTime.class)
            .single();

        assertEquals(firstRead, secondRead);
    }

    @Test
    void preventsDuplicateNotifications() {

        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbc.sql("""
                INSERT INTO notification
                    (event_id, incident_id, recipient_user_id,
                     type, message)
                VALUES
                    (10001, 10001, 10001,
                     'ASSIGNMENT_CREATED', 'Duplicate')
                """).update()
        );
    }

    @Test
    void preventsDuplicateEscalations() {

        jdbc.sql("""
            INSERT INTO escalation
                (assignment_id, level, reason)
            VALUES
                (10001, 1, 'Acknowledgement overdue')
            """).update();

        assertThrows(
            DataIntegrityViolationException.class,
            () -> jdbc.sql("""
                INSERT INTO escalation
                    (assignment_id, level, reason)
                VALUES
                    (10001, 1, 'Duplicate escalation')
                """).update()
        );
    }

    @Test
    void notificationsAreNewestFirstWithStableTieBreaking() {

        try {
            jdbc.sql("""
                UPDATE notification
                SET created_at = '2026-11-24T09:00:00Z'
                WHERE notification_id = 101
                """).update();

            jdbc.sql("""
                INSERT INTO domain_event (
                    event_id, type, incident_id,
                    assignment_id, payload
                )
                SELECT v.id, e.type, e.incident_id,
                       e.assignment_id, e.payload
                FROM domain_event e
                CROSS JOIN (VALUES (10002), (10003)) v(id)
                WHERE e.event_id = 10001
                """).update();

            jdbc.sql("""
                INSERT INTO notification (
                    notification_id, event_id, incident_id,
                    recipient_user_id, type, message, created_at
                )
                VALUES
                    (103, 10002, 10001, 10001,
                     'ASSIGNMENT_CREATED', 'Newer',
                     '2026-11-24T10:00:00Z'),
                    (104, 10003, 10001, 10001,
                     'ASSIGNMENT_CREATED', 'Latest ID',
                     '2026-11-24T10:00:00Z')
                """).update();

            var ids = repository.findByRecipient(10001L)
                .stream()
                .map(NotificationResponse::id)
                .toList();

            assertEquals(
                java.util.List.of(104L, 103L, 101L),
                ids
            );

        } finally {
            jdbc.sql("""
                DELETE FROM notification
                WHERE event_id IN (10002, 10003)
                """).update();

            jdbc.sql("""
                DELETE FROM domain_event
                WHERE event_id IN (10002, 10003)
                """).update();
        }
    }

}