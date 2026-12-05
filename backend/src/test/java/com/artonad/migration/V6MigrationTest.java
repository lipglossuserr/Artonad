package com.artonad.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Proves the upgrade keeps Sprint 1 rows intact and that the DATABASE itself refuses
 * double-booking, bad capability codes and tampering with the audit log.
 */
class V6MigrationTest {

    private static PostgreSQLContainer<?> db;
    private static JdbcClient jdbc;
    private static long legacyLifeguardId;
    private static long legacyFirefighterId;
    private static long legacyDrowningId;
    private static long legacyDeclinedFireId;

    @BeforeAll
    static void upgradeADatabaseThatSprintOneLeftBehind() {
        db = new PostgreSQLContainer<>(
                DockerImageName.parse("postgis/postgis:18-3.6").asCompatibleSubstituteFor("postgres"));
        db.start();

        // 1) The database exactly as Sprint 1 left it: V1..V4 only.
        flyway().target("4").load().migrate();
        jdbc = JdbcClient.create(new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()));

        // 2) Legacy rows that must survive.
        legacyLifeguardId = newResponder("Legacy Lifeguard", "LIFEGUARD");
        legacyFirefighterId = newResponder("Legacy Firefighter", "FIREFIGHTER");
        legacyDrowningId = newIncident("DROWNING", "REPORTED");
        legacyDeclinedFireId = newIncident("FIRE", "DECLINED");

        // 3) Upgrade to the newest migration (V5 + V6).
        flyway().load().migrate();
    }

    @AfterAll
    static void stopDatabase() {
        db.stop();
    }

    @AfterEach
    void removeAssignmentsAndEvents() {
        jdbc.sql("DELETE FROM domain_event").update();
        jdbc.sql("DELETE FROM assignment").update();
    }

    // ---------- upgrade keeps and enriches legacy data ----------

    @Test
    void legacyRespondersGetTheirRoleDerivedCapability() {
        assertThat(capabilities(legacyLifeguardId)).containsExactly("water_rescue");
        assertThat(capabilities(legacyFirefighterId)).containsExactly("firefighting");
    }

    @Test
    void legacyIncidentsAreLinkedToTheActiveRuleOfTheirType() {
        String ruleType = jdbc.sql("""
                        SELECT r.incident_type FROM incidents i
                        JOIN response_rule r ON r.rule_id = i.rule_id WHERE i.id = :id
                        """)
                .param("id", legacyDrowningId).query(String.class).single();
        assertThat(ruleType).isEqualTo("DROWNING");

        Long unlinked = jdbc.sql("SELECT count(*) FROM incidents WHERE id IN (:a, :b) AND rule_id IS NULL")
                .param("a", legacyDrowningId).param("b", legacyDeclinedFireId)
                .query(Long.class).single();
        assertThat(unlinked).isZero();
    }

    @Test
    void legacyDeclinedStatusStaysReadableAndNewStatusesAreAccepted() {
        String status = jdbc.sql("SELECT status FROM incidents WHERE id = :id")
                .param("id", legacyDeclinedFireId).query(String.class).single();
        assertThat(status).isEqualTo("DECLINED");

        long id = newIncident("FIRE", "REPORTED");
        setIncidentStatus(id, "EN_ROUTE");
        setIncidentStatus(id, "ON_SCENE");
        assertThatThrownBy(() -> setIncidentStatus(id, "BOGUS"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------- profile and capability rules ----------

    @Test
    void anAccountCanBeLinkedToOnlyOneResponder() {
        long user = newUser("link-user", "RESPONDER");
        long first = newResponder("Linked A", "LIFEGUARD");
        long second = newResponder("Linked B", "LIFEGUARD");
        linkAccount(first, user);

        assertThatThrownBy(() -> linkAccount(second, user))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anUnknownCapabilityCodeIsRejected() {
        long responder = newResponder("Capability Test", "LIFEGUARD");
        assertThatThrownBy(() -> jdbc.sql(
                        "INSERT INTO responder_capability (responder_id, capability_code) VALUES (:r, 'underwater_basket_weaving')")
                .param("r", responder).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------- the double-booking guard ----------

    @Test
    void aResponderCannotHaveTwoActiveAssignments() {
        long staff = newUser("staff-a", "COORDINATOR");
        long responder = newResponder("Busy", "LIFEGUARD");
        long first = newIncident("DROWNING", "REPORTED");
        long second = newIncident("DROWNING", "REPORTED");
        assign(first, responder, staff, "PENDING");

        assertThatThrownBy(() -> assign(second, responder, staff, "ACCEPTED"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anIncidentCannotHaveTwoActiveAssignments() {
        long staff = newUser("staff-b", "COORDINATOR");
        long one = newResponder("Responder One", "LIFEGUARD");
        long two = newResponder("Responder Two", "LIFEGUARD");
        long incident = newIncident("DROWNING", "REPORTED");
        assign(incident, one, staff, "EN_ROUTE");

        assertThatThrownBy(() -> assign(incident, two, staff, "PENDING"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void finishedAssignmentsReleaseTheReservation() {
        long staff = newUser("staff-c", "COORDINATOR");
        long responder = newResponder("Free Again", "LIFEGUARD");
        long incident = newIncident("DROWNING", "REPORTED");

        assign(incident, responder, staff, "DECLINED");
        assign(incident, responder, staff, "CANCELLED");
        assign(incident, responder, staff, "COMPLETED");
        assign(incident, responder, staff, "PENDING");      // allowed: the others are terminal

        Long total = jdbc.sql("SELECT count(*) FROM assignment WHERE incident_id = :i")
                .param("i", incident).query(Long.class).single();
        assertThat(total).isEqualTo(4);
    }

    @Test
    void aCancelledAssignmentNeedsAReason() {
        long staff = newUser("staff-d", "COORDINATOR");
        long responder = newResponder("No Reason", "LIFEGUARD");
        long incident = newIncident("DROWNING", "REPORTED");

        assertThatThrownBy(() -> jdbc.sql("""
                        INSERT INTO assignment (incident_id, responder_id, assigned_by, status, ack_deadline_at)
                        VALUES (:i, :r, :u, 'CANCELLED', now())
                        """)
                .param("i", incident).param("r", responder).param("u", staff).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------- audit and outbox ----------

    @Test
    void theIncidentLogCanBeAppendedButNeverChanged() {
        long incident = newIncident("FIRE", "REPORTED");
        jdbc.sql("INSERT INTO incident_log (incident_id, action) VALUES (:i, 'TEST')")
                .param("i", incident).update();

        assertThatThrownBy(() -> jdbc.sql("UPDATE incident_log SET action = 'TAMPERED' WHERE incident_id = :i")
                .param("i", incident).update())
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM incident_log WHERE incident_id = :i")
                .param("i", incident).update())
                .hasMessageContaining("append-only");
    }

    @Test
    void domainEventTypesAreLimitedToTheContractList() {
        long incident = newIncident("FIRE", "REPORTED");
        insertEvent("ASSIGNMENT_CREATED", incident);

        assertThatThrownBy(() -> insertEvent("MADE_UP_EVENT", incident))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------- helpers ----------

    private static FluentConfiguration flyway() {
        return Flyway.configure()
                .dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword())
                .locations("classpath:db/migration");
    }

    private static long newResponder(String name, String role) {
        return jdbc.sql("""
                        INSERT INTO responders (name, role, available, lat, lng)
                        VALUES (:n, :r, TRUE, 21.426, 91.971) RETURNING id
                        """)
                .param("n", name).param("r", role).query(Long.class).single();
    }

    private static long newIncident(String type, String status) {
        return jdbc.sql("""
                        INSERT INTO incidents (type, severity, people_count, lat, lng, status)
                        VALUES (:t, 'HIGH', 1, 21.426, 91.971, :s) RETURNING id
                        """)
                .param("t", type).param("s", status).query(Long.class).single();
    }

    private static long newUser(String username, String role) {
        return jdbc.sql("""
                        INSERT INTO app_user (name, username, password_hash, role)
                        VALUES (:u, :u, 'not-a-real-hash', :r) RETURNING user_id
                        """)
                .param("u", username).param("r", role).query(Long.class).single();
    }

    private static void linkAccount(long responderId, long userId) {
        jdbc.sql("UPDATE responders SET user_id = :u WHERE id = :r")
                .param("u", userId).param("r", responderId).update();
    }

    private static void setIncidentStatus(long incidentId, String status) {
        jdbc.sql("UPDATE incidents SET status = :s WHERE id = :id")
                .param("s", status).param("id", incidentId).update();
    }

    private static void assign(long incidentId, long responderId, long assignedBy, String status) {
        jdbc.sql("""
                        INSERT INTO assignment (incident_id, responder_id, assigned_by, status,
                                                ack_deadline_at, cancellation_reason)
                        VALUES (:i, :r, :u, :s, now() + interval '5 minutes',
                                CASE WHEN CAST(:s AS VARCHAR(20)) = 'CANCELLED' THEN 'test' END)
                        """)
                .param("i", incidentId).param("r", responderId)
                .param("u", assignedBy).param("s", status).update();
    }

    private static void insertEvent(String type, long incidentId) {
        jdbc.sql("INSERT INTO domain_event (type, incident_id) VALUES (:t, :i)")
                .param("t", type).param("i", incidentId).update();
    }

    private static List<String> capabilities(long responderId) {
        return jdbc.sql("""
                        SELECT capability_code FROM responder_capability
                        WHERE responder_id = :id ORDER BY capability_code
                        """)
                .param("id", responderId).query(String.class).list();
    }
}