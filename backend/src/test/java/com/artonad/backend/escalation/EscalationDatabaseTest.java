package com.artonad.backend.escalation;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class EscalationDatabaseTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
        new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:18-3.6")
                .asCompatibleSubstituteFor("postgres")
        );

    static JdbcClient jdbc;
    static EscalationService service;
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

            scripts.addScript(
                new ClassPathResource(file)
            );
        }

        scripts.execute(dataSource);

        jdbc = JdbcClient.create(dataSource);

        service = new EscalationService(
            new EscalationRepository(jdbc)
        );

        transaction = new TransactionTemplate(
            new JdbcTransactionManager(dataSource)
        );
    }

    @BeforeEach
    void resetAssignment() {

        jdbc.sql("DELETE FROM notification").update();
        jdbc.sql("DELETE FROM escalation").update();

        jdbc.sql("""
            DELETE FROM domain_event
            WHERE type = 'ACK_OVERDUE'
            """).update();

        jdbc.sql("""
            DELETE FROM incident_log
            WHERE action = 'ACK_OVERDUE'
            """).update();

        jdbc.sql("""
            UPDATE assignment
            SET status = 'PENDING',
                overdue_at = NULL,
                acknowledged_at = NULL,
                ack_deadline_at =
                    CURRENT_TIMESTAMP - INTERVAL '1 minute'
            WHERE assignment_id = 10001
            """).update();
    }

    private boolean process() {

        return Boolean.TRUE.equals(
            transaction.execute(
                status ->
                    service.processAssignment(10001L)
            )
        );
    }

    private long escalationCount() {

        return jdbc.sql(
            "SELECT COUNT(*) FROM escalation"
        ).query(Long.class).single();
    }

    private long overdueEventCount() {

        return jdbc.sql("""
            SELECT COUNT(*)
            FROM domain_event
            WHERE type = 'ACK_OVERDUE'
            """).query(Long.class).single();
    }

    private long overdueAuditCount() {

        return jdbc.sql("""
            SELECT COUNT(*)
            FROM incident_log
            WHERE action = 'ACK_OVERDUE'
            """).query(Long.class).single();
    }

    private boolean isOverdue() {

        return jdbc.sql("""
            SELECT overdue_at IS NOT NULL
            FROM assignment
            WHERE assignment_id = 10001
            """).query(Boolean.class).single();
    }

    @Test
    void detectsExpiredPendingAssignment() {

        assertTrue(
            service.findCandidates().contains(10001L)
        );

        assertTrue(process());

        assertTrue(isOverdue());
        assertEquals(1, escalationCount());
        assertEquals(1, overdueEventCount());
        assertEquals(1, overdueAuditCount());
    }

    @Test
    void doesNotEscalateTwice() {

        assertTrue(process());
        assertFalse(process());

        assertEquals(1, escalationCount());
        assertEquals(1, overdueEventCount());
        assertEquals(1, overdueAuditCount());
    }

    @Test
    void doesNotEscalateBeforeDeadline() {

        jdbc.sql("""
            UPDATE assignment
            SET ack_deadline_at =
                CURRENT_TIMESTAMP + INTERVAL '5 minutes'
            WHERE assignment_id = 10001
            """).update();

        assertTrue(service.findCandidates().isEmpty());

        assertFalse(process());
        assertFalse(isOverdue());
        assertEquals(0, escalationCount());
    }

    @Test
    void doesNotEscalateAcceptedAssignment() {

        jdbc.sql("""
            UPDATE assignment
            SET status = 'ACCEPTED',
                acknowledged_at = CURRENT_TIMESTAMP
            WHERE assignment_id = 10001
            """).update();

        assertFalse(process());

        assertEquals(0, escalationCount());
        assertEquals(0, overdueEventCount());
    }

    @Test
    void doesNotEscalateTerminalAssignments() {

        for (String status : List.of(
            "DECLINED",
            "CANCELLED",
            "COMPLETED"
        )) {

            jdbc.sql("""
                UPDATE assignment
                SET status = :status
                WHERE assignment_id = 10001
                """)
                .param("status", status)
                .update();

            assertFalse(process());
        }

        assertEquals(0, escalationCount());
    }

    @Test
    void escalationDoesNotChangeAssignmentStatus() {

        assertTrue(process());

        String status = jdbc.sql("""
            SELECT status FROM assignment
            WHERE assignment_id = 10001
            """).query(String.class).single();

        assertEquals("PENDING", status);
    }

    @Test
    void rollsBackAllEscalationChangesOnFailure() {

        assertThrows(
            IllegalStateException.class,
            () -> transaction.executeWithoutResult(status -> {

                assertTrue(
                    service.processAssignment(10001L)
                );

                throw new IllegalStateException(
                    "Simulated transaction failure"
                );
            })
        );

        assertFalse(isOverdue());
        assertEquals(0, escalationCount());
        assertEquals(0, overdueEventCount());
        assertEquals(0, overdueAuditCount());

        assertTrue(process());
    }

    @Test
    void ignoresMissingAssignment() {

        boolean result = Boolean.TRUE.equals(
            transaction.execute(status ->
                service.processAssignment(99999L)
            )
        );

        assertFalse(result);
        assertEquals(0, escalationCount());
    }

    @Test
    void overdueEventContainsSharedPayload() {

        assertTrue(process());

        var payload = jdbc.sql("""
            SELECT
                payload ->> 'assignmentStatus' AS assignment_status,
                payload ->> 'incidentStatus' AS incident_status,
                payload ->> 'assigneeUserId' AS assignee_id,
                payload ->> 'reporterUserId' AS reporter_id
            FROM domain_event
            WHERE type = 'ACK_OVERDUE'
            """)
            .query((rs, rowNum) -> List.of(
                rs.getString("assignment_status"),
                rs.getString("incident_status"),
                rs.getString("assignee_id"),
                rs.getString("reporter_id")
            ))
            .single();

        assertEquals(
            List.of("PENDING", "ASSIGNED", "10001", "10003"),
            payload
        );
    }


    @org.springframework.context.annotation.Configuration(
        proxyBeanMethods = false
    )
    @org.springframework.transaction.annotation.EnableTransactionManagement
    static class TransactionConfig {}

    private org.springframework.context.annotation.AnnotationConfigApplicationContext
            springContext() {

        var context =
            new org.springframework.context.annotation.AnnotationConfigApplicationContext();

        context.register(TransactionConfig.class);

        context.registerBean(
            JdbcClient.class,
            () -> jdbc
        );

        context.registerBean(
            "transactionManager",
            org.springframework.transaction.PlatformTransactionManager.class,
            () -> transaction.getTransactionManager()
        );

        context.registerBean(EscalationRepository.class);
        context.registerBean(EscalationService.class);

        context.registerBean(
            com.artonad.backend.notification.DomainEventRepository.class
        );

        context.registerBean(
            com.artonad.backend.notification.DomainEventConsumer.class
        );

        context.refresh();

        return context;
    }

    @Test
    void completeEscalationNotificationWorkflow() {

        jdbc.sql("""
            UPDATE domain_event
            SET processed_at = CURRENT_TIMESTAMP
            WHERE event_id = 10001
            """).update();

        try (var context = springContext()) {

            var escalationService =
                context.getBean(EscalationService.class);

            var consumer = context.getBean(
                com.artonad.backend.notification.DomainEventConsumer.class
            );

            assertTrue(
                org.springframework.aop.support.AopUtils
                    .isAopProxy(escalationService)
            );

            assertTrue(
                org.springframework.aop.support.AopUtils
                    .isAopProxy(consumer)
            );

            assertTrue(
                escalationService.processAssignment(10001L)
            );

            assertTrue(consumer.processNextEvent());

            var expected = jdbc.sql("""
                SELECT user_id
                FROM app_user
                WHERE role IN ('ADMIN', 'COORDINATOR')
                ORDER BY user_id
                """).query(Long.class).list();

            assertFalse(expected.isEmpty());

            var actual = jdbc.sql("""
                SELECT recipient_user_id
                FROM notification
                WHERE type = 'ACK_OVERDUE'
                ORDER BY recipient_user_id
                """).query(Long.class).list();

            assertEquals(expected, actual);

            assertEquals(1, escalationCount());
            assertEquals(1, overdueEventCount());
            assertEquals(1, overdueAuditCount());

            assertFalse(
                escalationService.processAssignment(10001L)
            );

            assertFalse(consumer.processNextEvent());

        } finally {

            jdbc.sql("""
                UPDATE domain_event
                SET processed_at = NULL
                WHERE event_id = 10001
                """).update();
        }
    }

    @Test
    void springManagedTransactionRollsBackOnDatabaseFailure() {

        // Create an intentional duplicate escalation
        // so insertion fails after overdue_at is updated.

        jdbc.sql("""
            INSERT INTO escalation (
                assignment_id, level, reason
            )
            VALUES (10001, 1, 'Existing escalation')
            """).update();

        try (var context = springContext()) {

            var escalationService =
                context.getBean(EscalationService.class);

            assertThrows(
                org.springframework.dao.DataIntegrityViolationException.class,
                () -> escalationService.processAssignment(10001L)
            );

            assertFalse(isOverdue());
            assertEquals(1, escalationCount());
            assertEquals(0, overdueEventCount());
            assertEquals(0, overdueAuditCount());
        }
    }

    @Test
    void concurrentEscalationCreatesOnlyOneAlert()
            throws Exception {

        var executor =
            java.util.concurrent.Executors.newFixedThreadPool(2);

        var start =
            new java.util.concurrent.CountDownLatch(1);

        try {

            java.util.concurrent.Callable<Boolean> task = () -> {
                start.await();
                return process();
            };

            var first = executor.submit(task);
            var second = executor.submit(task);

            start.countDown();

            boolean result1 = first.get(
                15, java.util.concurrent.TimeUnit.SECONDS
            );

            boolean result2 = second.get(
                15, java.util.concurrent.TimeUnit.SECONDS
            );

            assertTrue(result1 ^ result2);

            assertTrue(isOverdue());
            assertEquals(1, escalationCount());
            assertEquals(1, overdueEventCount());
            assertEquals(1, overdueAuditCount());

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void committedAcceptancePreventsCompetingEscalation()
            throws Exception {

        var executor =
            java.util.concurrent.Executors.newSingleThreadExecutor();

        var started =
            new java.util.concurrent.CountDownLatch(1);

        try {

            // Simulate Dev1's acceptance transaction
            // using the agreed shared lock order.

            java.util.concurrent.Future<Boolean> competing =
                transaction.execute(status -> {

                    jdbc.sql("""
                        SELECT id FROM incidents
                        WHERE id = 10001
                        FOR UPDATE
                        """).query(Long.class).single();

                    jdbc.sql("""
                        SELECT id FROM responders
                        WHERE id = 10001
                        FOR UPDATE
                        """).query(Long.class).single();

                    jdbc.sql("""
                        UPDATE assignment
                        SET status = 'ACCEPTED',
                            acknowledged_at = CURRENT_TIMESTAMP
                        WHERE assignment_id = 10001
                        """).update();

                    var future = executor.submit(() -> {
                        started.countDown();
                        return process();
                    });

                    try {

                        assertTrue(started.await(
                            5, java.util.concurrent.TimeUnit.SECONDS
                        ));

                    } catch (InterruptedException ex) {

                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }

                    return future;
                });

            assertNotNull(competing);

            assertFalse(competing.get(
                15, java.util.concurrent.TimeUnit.SECONDS
            ));

            assertFalse(isOverdue());
            assertEquals(0, escalationCount());
            assertEquals(0, overdueEventCount());
            assertEquals(0, overdueAuditCount());

        } finally {
            executor.shutdownNow();
        }
    }

}