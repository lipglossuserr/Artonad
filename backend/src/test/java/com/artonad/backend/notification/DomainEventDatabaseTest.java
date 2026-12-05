package com.artonad.backend.notification;

import com.artonad.backend.timeline.TimelineService;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class DomainEventDatabaseTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
        new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:18-3.6")
                .asCompatibleSubstituteFor("postgres")
        );

    static JdbcClient jdbc;
    static DomainEventRepository repository;
    static DomainEventConsumer consumer;
    static TimelineService timeline;
    static TransactionTemplate transaction;

    @BeforeAll
    static void initializeDatabase() {

        var dataSource = new DriverManagerDataSource(
            postgres.getJdbcUrl(),
            postgres.getUsername(),
            postgres.getPassword()
        );

        var scripts = new ResourceDatabasePopulator();

        for (String file : List.of(
            "db/migration/V1__init_schema.sql",
            "db/migration/V2__users.sql",
            "db/migration/V3__seed_demo_users.sql",
            "db/migration/V4__seed_demo_admin.sql",
            "db/migration/V5__roles_and_response_rules.sql",
            "fixtures/dev2_domain_fixture.sql",
            "db/migration/V7__notifications_and_escalation.sql"
        )) {
            scripts.addScript(new ClassPathResource(file));
        }

        scripts.execute(dataSource);

        jdbc = JdbcClient.create(dataSource);
        repository = new DomainEventRepository(jdbc);
        consumer = new DomainEventConsumer(repository);
        timeline = new TimelineService(jdbc);

        transaction = new TransactionTemplate(
            new JdbcTransactionManager(dataSource)
        );
    }

    @BeforeEach
    void resetTestEvents() {

        jdbc.sql("DELETE FROM notification").update();

        jdbc.sql("DELETE FROM notification_event_retry").update();

        jdbc.sql("""
            DELETE FROM domain_event
            WHERE event_id = 10002
            """).update();

        jdbc.sql("""
            UPDATE domain_event
            SET processed_at = NULL,
                type = 'ASSIGNMENT_CREATED'
            WHERE event_id = 10001
            """).update();
    }

    private boolean process() {
        return Boolean.TRUE.equals(
            transaction.execute(
                status -> consumer.processNextEvent()
            )
        );
    }

    private long notificationCount() {
        return jdbc.sql(
            "SELECT COUNT(*) FROM notification"
        ).query(Long.class).single();
    }

    private boolean processed() {
        return jdbc.sql("""
            SELECT processed_at IS NOT NULL
            FROM domain_event
            WHERE event_id = 10001
            """).query(Boolean.class).single();
    }

    private List<Long> recipients() {
        return jdbc.sql("""
            SELECT recipient_user_id
            FROM notification
            ORDER BY recipient_user_id
            """).query(Long.class).list();
    }

    @Test
    void createsNotificationAndMarksEventProcessed() {

        assertTrue(process());
        assertEquals(1, notificationCount());
        assertEquals(List.of(10001L), recipients());
        assertTrue(processed());
        assertFalse(process());
    }

    @Test
    void repeatedEventDoesNotDuplicateNotification() {

        assertTrue(process());

        jdbc.sql("""
            UPDATE domain_event
            SET processed_at = NULL
            WHERE event_id = 10001
            """).update();

        assertTrue(process());

        assertEquals(1, notificationCount());
        assertTrue(processed());
    }

    @Test
    void notifiesAllStaff() {

        jdbc.sql("""
            UPDATE domain_event
            SET type = 'ACK_OVERDUE'
            WHERE event_id = 10001
            """).update();

        assertTrue(process());

        assertEquals(
            repository.findStaffRecipients(),
            recipients()
        );
    }

    @Test
    void notifiesOriginalReporter() {

        jdbc.sql("""
            UPDATE domain_event
            SET type = 'INCIDENT_RESOLVED'
            WHERE event_id = 10001
            """).update();

        assertTrue(process());

        assertEquals(List.of(10003L), recipients());
    }

    @Test
    void rollbackPreservesUnprocessedEvent() {

        assertThrows(
            IllegalStateException.class,
            () -> transaction.executeWithoutResult(status -> {

                assertTrue(consumer.processNextEvent());

                throw new IllegalStateException(
                    "Simulated transaction failure"
                );
            })
        );

        assertEquals(0, notificationCount());
        assertFalse(processed());

        assertTrue(process());
        assertEquals(1, notificationCount());
        assertTrue(processed());
    }

    @Test
    void concurrentConsumerSkipsLockedEvent() {

        var executor = Executors.newSingleThreadExecutor();

        try {
            transaction.executeWithoutResult(status -> {

                assertTrue(
                    repository.lockNextEvent().isPresent()
                );

                try {
                    var competing = executor.submit(
                        () -> process()
                    );

                    assertFalse(
                        competing.get(10, TimeUnit.SECONDS)
                    );

                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }

                assertTrue(consumer.processNextEvent());
            });
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, notificationCount());
        assertTrue(processed());
    }

    @Test
    void timelineReturnsChronologicalAuditEvents() {

        var events = timeline.getTimeline(10001L);

        assertEquals(2, events.size());

        assertEquals(102L, events.get(0).id());
        assertEquals("REPORTED", events.get(0).fromStatus());
        assertEquals("ASSIGNED", events.get(0).toStatus());

        assertEquals(101L, events.get(1).id());
        assertEquals("ACK_OVERDUE", events.get(1).action());
        assertNull(events.get(1).actorUserId());
    }

    @Test
    void handlesEmptyAndMissingIncidentTimelines() {

        assertTrue(
            timeline.getTimeline(10002L).isEmpty()
        );

        var error = assertThrows(
            ResponseStatusException.class,
            () -> timeline.getTimeline(99999L)
        );

        assertEquals(
            HttpStatus.NOT_FOUND,
            error.getStatusCode()
        );
    }

    private void recordFailedEvent() {

        var error = assertThrows(
            DomainEventConsumer.EventProcessingException.class,
            this::process
        );

        var retryService = new DomainEventRetryService(jdbc);

        transaction.executeWithoutResult(status ->
            retryService.recordFailure(error.eventId())
        );
    }

    @Test
    void failedEventDoesNotBlockLaterEvents() {

        jdbc.sql("""
            UPDATE domain_event
            SET type = 'UNKNOWN_EVENT'
            WHERE event_id = 10001
            """).update();

        jdbc.sql("""
            INSERT INTO domain_event (
                event_id, type, incident_id, assignment_id,
                payload
            )
            SELECT
                10002, 'ASSIGNMENT_CREATED', 10001, 10001,
                payload
            FROM domain_event
            WHERE event_id = 10001
            """).update();

        recordFailedEvent();

        assertFalse(processed());

        assertTrue(process());

        assertEquals(1, notificationCount());

        assertFalse(processed());
    }

    @Test
    void permanentlyFailingEventStopsAutomaticRetries() {

        jdbc.sql("""
            UPDATE domain_event
            SET type = 'UNKNOWN_EVENT'
            WHERE event_id = 10001
            """).update();

        for (int i = 0; i < 5; i++) {

            recordFailedEvent();

            // Simulate elapsed retry delay.
            jdbc.sql("""
                UPDATE notification_event_retry
                SET next_retry_at =
                    CURRENT_TIMESTAMP - INTERVAL '1 second'
                WHERE event_id = 10001
                """).update();
        }

        int failures = jdbc.sql("""
            SELECT failure_count
            FROM notification_event_retry
            WHERE event_id = 10001
            """).query(Integer.class).single();

        boolean deadLettered = jdbc.sql("""
            SELECT dead_lettered_at IS NOT NULL
            FROM notification_event_retry
            WHERE event_id = 10001
            """).query(Boolean.class).single();

        assertEquals(5, failures);
        assertTrue(deadLettered);
        assertFalse(process());
        assertFalse(processed());
    }

    @Test
    void temporarilyFailedEventCanRecover() {

        jdbc.sql("""
            UPDATE domain_event
            SET type = 'UNKNOWN_EVENT'
            WHERE event_id = 10001
            """).update();

        recordFailedEvent();

        assertFalse(process());

        jdbc.sql("""
            UPDATE domain_event
            SET type = 'ASSIGNMENT_CREATED'
            WHERE event_id = 10001
            """).update();

        jdbc.sql("""
            UPDATE notification_event_retry
            SET next_retry_at =
                CURRENT_TIMESTAMP - INTERVAL '1 second'
            WHERE event_id = 10001
            """).update();

        assertTrue(process());
        assertTrue(processed());
        assertEquals(1, notificationCount());
    }


    @Test
    void preservesOriginalAssigneeRecipient() {

        jdbc.sql("""
            UPDATE responders
            SET user_id = NULL
            WHERE id = 10001
            """).update();

        try {
            assertTrue(process());
            assertEquals(List.of(10001L), recipients());
        } finally {
            jdbc.sql("""
                UPDATE responders
                SET user_id = 10001
                WHERE id = 10001
                """).update();
        }
    }

    @Test
    void preservesOriginalReporterRecipient() {

        jdbc.sql("""
            UPDATE domain_event
            SET type = 'INCIDENT_RESOLVED'
            WHERE event_id = 10001
            """).update();

        jdbc.sql("""
            UPDATE incidents
            SET reporter_id = 10002
            WHERE id = 10001
            """).update();

        try {
            assertTrue(process());
            assertEquals(List.of(10003L), recipients());
        } finally {
            jdbc.sql("""
                UPDATE incidents
                SET reporter_id = 10003
                WHERE id = 10001
                """).update();
        }
    }

}