package com.artonad.assignment;

import com.artonad.support.AbstractApiTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 2, Dev 1, Phase 5: the responder's side of an assignment.
 * GET /assignments/me, POST /assignments/{id}/decision, PATCH /assignments/{id}/status.
 *
 * Real PostGIS, real security filter chain, real JWTs (see AbstractApiTest).
 */
class AssignmentResponderApiTest extends AbstractApiTest {

    private static final String DROWNING = """
            {"type":"DROWNING","peopleCount":2,"location":{"lat":21.4260,"lng":91.9710}}""";

    // ---------- helpers ----------

    private String admin()   { return bearer(userId("admin1"), "ADMIN"); }
    private String tourist() { return bearer(userId("tourist1"), "TOURIST"); }

    private long accountOfResponder(long responderId) {
        return jdbc.sql("SELECT user_id FROM responders WHERE id = :id").param("id", responderId)
                .query(Long.class).single();
    }

    private String asResponder(long responderId) {
        return bearer(accountOfResponder(responderId), "RESPONDER");
    }

    private long reportDrowning() throws Exception {
        String json = mockMvc.perform(post("/api/v1/incidents")
                        .header("Authorization", tourist())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(DROWNING))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private long dispatchOk(long incidentId, long responderId) throws Exception {
        String json = mockMvc.perform(post("/api/v1/incidents/" + incidentId + "/assignments")
                        .header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responderId\": " + responderId + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    /** A drowning with one nearby lifeguard, already dispatched. */
    private record Scene(long responder, long incident, long assignment) {}

    private Scene dispatchedScene(String name) throws Exception {
        long responder = responderWithAccount(name, "water_rescue", 21.4261);
        long incident = reportDrowning();
        return new Scene(responder, incident, dispatchOk(incident, responder));
    }

    private ResultActions decision(long assignmentId, String body, String authorization) throws Exception {
        var request = post("/api/v1/assignments/" + assignmentId + "/decision")
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (authorization != null) request.header("Authorization", authorization);
        return mockMvc.perform(request);
    }

    private ResultActions accept(long assignmentId, String authorization) throws Exception {
        return decision(assignmentId, "{\"decision\":\"ACCEPT\"}", authorization);
    }

    private ResultActions decline(long assignmentId, String authorization) throws Exception {
        return decision(assignmentId, "{\"decision\":\"DECLINE\"}", authorization);
    }

    private ResultActions progress(long assignmentId, String statusJson, String authorization) throws Exception {
        var request = patch("/api/v1/assignments/" + assignmentId + "/status")
                .contentType(MediaType.APPLICATION_JSON).content(statusJson);
        if (authorization != null) request.header("Authorization", authorization);
        return mockMvc.perform(request);
    }

    private ResultActions moveTo(long assignmentId, String target, String authorization) throws Exception {
        return progress(assignmentId, "{\"status\":\"" + target + "\"}", authorization);
    }

    private void cancelByStaff(long assignmentId, String reason) throws Exception {
        mockMvc.perform(post("/api/v1/assignments/" + assignmentId + "/cancel")
                        .header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + reason + "\"}"))
                .andExpect(status().isOk());
    }

    private String incidentStatus(long id) {
        return jdbc.sql("SELECT status FROM incidents WHERE id = :id").param("id", id).query(String.class).single();
    }

    private String assignmentStatus(long id) {
        return jdbc.sql("SELECT status FROM assignment WHERE assignment_id = :id").param("id", id)
                .query(String.class).single();
    }

    private long rows(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    /** What a refused request must leave untouched: audit rows, outbox rows and both statuses. */
    private List<Object> snapshot(Scene scene) {
        return List.of(rows("incident_log"), rows("domain_event"),
                incidentStatus(scene.incident()), assignmentStatus(scene.assignment()));
    }

    private List<String> auditActions(long incidentId) {
        return jdbc.sql("SELECT action FROM incident_log WHERE incident_id = :i ORDER BY log_id")
                .param("i", incidentId).query(String.class).list();
    }

    private List<String> eventTypes(long incidentId) {
        return jdbc.sql("SELECT type FROM domain_event WHERE incident_id = :i ORDER BY event_id")
                .param("i", incidentId).query(String.class).list();
    }

    // ---------- GET /assignments/me ----------

    @Test
    void myAssignmentsAreMyOwnAndNewestFirst() throws Exception {
        long mine = responderWithAccount("me-a", "water_rescue", 21.4261);
        long other = responderWithAccount("me-b", "water_rescue", 21.4262);

        long firstIncident = reportDrowning();
        long first = dispatchOk(firstIncident, mine);
        decline(first, asResponder(mine)).andExpect(status().isOk());   // frees "me-a" for the next one
        long secondIncident = reportDrowning();
        long second = dispatchOk(secondIncident, mine);
        long otherIncident = reportDrowning();
        long othersAssignment = dispatchOk(otherIncident, other);

        mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", asResponder(mine)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(second))
                .andExpect(jsonPath("$[0].incidentId").value(secondIncident))
                .andExpect(jsonPath("$[0].responderId").value(mine))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].ackDeadlineAt").isString())
                .andExpect(jsonPath("$[0].overdue").value(false))
                .andExpect(jsonPath("$[1].id").value(first))
                .andExpect(jsonPath("$[1].status").value("DECLINED"))
                .andExpect(jsonPath("$[1].acknowledgedAt").isString());

        mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", asResponder(other)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(othersAssignment));
    }

    @Test
    void aResponderWithNothingAssignedGetsAnEmptyList() throws Exception {
        long idle = responderWithAccount("me-idle", "water_rescue", 21.4261);

        mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", asResponder(idle)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void aResponderAccountWithoutAProfileGets404() throws Exception {
        String noProfile = bearer(account("me-no-profile", "RESPONDER"), "RESPONDER");

        mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", noProfile))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value(containsString("responder profile")));
    }

    @Test
    void onlyRespondersHaveAnAssignmentList() throws Exception {
        mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", tourist()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", admin()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/assignments/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void theNumericPathStillReachesTheStaffAndOwnerDetailEndpoint() throws Exception {
        Scene scene = dispatchedScene("me-detail");

        // GET /assignments/me must not swallow GET /assignments/{id}
        mockMvc.perform(get("/api/v1/assignments/" + scene.assignment()).header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(scene.assignment()));
    }

    // ---------- accept ----------

    @Test
    void acceptingMovesBothStatusesAndWritesTheAuditRowAndTheOutboxEvent() throws Exception {
        Scene scene = dispatchedScene("acc-lg");

        accept(scene.assignment(), asResponder(scene.responder()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(scene.assignment()))
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.acknowledgedAt").isString())
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.overdue").value(false));

        assertThat(assignmentStatus(scene.assignment())).isEqualTo("ACCEPTED");
        assertThat(incidentStatus(scene.incident())).isEqualTo("ACCEPTED");

        assertThat(auditActions(scene.incident())).containsExactly("ASSIGNMENT_CREATED", "ASSIGNMENT_ACCEPTED");
        String details = jdbc.sql("SELECT details::text FROM incident_log WHERE action = 'ASSIGNMENT_ACCEPTED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(details, "$.fromStatus")).isEqualTo("ASSIGNED");
        assertThat((String) JsonPath.read(details, "$.toStatus")).isEqualTo("ACCEPTED");
        assertThat((String) JsonPath.read(details, "$.assignmentStatus")).isEqualTo("ACCEPTED");
        assertThat(((Number) JsonPath.read(details, "$.assignmentId")).longValue()).isEqualTo(scene.assignment());
        assertThat(((Number) JsonPath.read(details, "$.responderId")).longValue()).isEqualTo(scene.responder());
        Long actor = jdbc.sql("SELECT user_id FROM incident_log WHERE action = 'ASSIGNMENT_ACCEPTED'")
                .query(Long.class).single();
        assertThat(actor).isEqualTo(accountOfResponder(scene.responder()));

        assertThat(eventTypes(scene.incident())).containsExactly("ASSIGNMENT_CREATED", "ASSIGNMENT_ACCEPTED");
        String payload = jdbc.sql("SELECT payload::text FROM domain_event WHERE type = 'ASSIGNMENT_ACCEPTED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(payload, "$.assignmentStatus")).isEqualTo("ACCEPTED");
        assertThat((String) JsonPath.read(payload, "$.incidentStatus")).isEqualTo("ACCEPTED");
        assertThat(((Number) JsonPath.read(payload, "$.assigneeUserId")).longValue())
                .isEqualTo(accountOfResponder(scene.responder()));
        assertThat(((Number) JsonPath.read(payload, "$.reporterUserId")).longValue())
                .isEqualTo(userId("tourist1"));
        assertThat(payload).doesNotContain("location");
        Boolean unprocessed = jdbc.sql("SELECT processed_at IS NULL FROM domain_event WHERE type = 'ASSIGNMENT_ACCEPTED'")
                .query(Boolean.class).single();
        assertThat(unprocessed).isTrue();
    }

    @Test
    void anOverdueAssignmentCanStillBeAcceptedBecauseOverdueIsOnlyAFlag() throws Exception {
        Scene scene = dispatchedScene("acc-late");
        jdbc.sql("""
                UPDATE assignment
                SET ack_deadline_at = now() - interval '10 minutes', overdue_at = now() - interval '5 minutes'
                WHERE assignment_id = :id
                """).param("id", scene.assignment()).update();

        mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", asResponder(scene.responder())))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].overdue").value(true));

        accept(scene.assignment(), asResponder(scene.responder()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.overdue").value(false));
        assertThat(incidentStatus(scene.incident())).isEqualTo("ACCEPTED");
    }

    // ---------- decline ----------

    @Test
    void decliningSendsTheIncidentBackToReportedAndFreesTheResponder() throws Exception {
        Scene scene = dispatchedScene("dec-lg");

        decline(scene.assignment(), asResponder(scene.responder()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.acknowledgedAt").isString());

        assertThat(assignmentStatus(scene.assignment())).isEqualTo("DECLINED");
        assertThat(incidentStatus(scene.incident())).isEqualTo("REPORTED");

        assertThat(auditActions(scene.incident())).containsExactly("ASSIGNMENT_CREATED", "ASSIGNMENT_DECLINED");
        String details = jdbc.sql("SELECT details::text FROM incident_log WHERE action = 'ASSIGNMENT_DECLINED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(details, "$.fromStatus")).isEqualTo("ASSIGNED");
        assertThat((String) JsonPath.read(details, "$.toStatus")).isEqualTo("REPORTED");
        assertThat(eventTypes(scene.incident())).containsExactly("ASSIGNMENT_CREATED", "ASSIGNMENT_DECLINED");
        String payload = jdbc.sql("SELECT payload::text FROM domain_event WHERE type = 'ASSIGNMENT_DECLINED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(payload, "$.incidentStatus")).isEqualTo("REPORTED");

        // The reservation is released: staff see the decliner as a candidate again, and can dispatch anyone.
        String recommendations = mockMvc.perform(get("/api/v1/incidents/" + scene.incident() + "/recommendations")
                        .header("Authorization", admin()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Number> ids = JsonPath.read(recommendations, "$[*].id");
        assertThat(ids).extracting(Number::longValue).contains(scene.responder());

        long again = dispatchOk(scene.incident(), scene.responder());
        assertThat(again).isNotEqualTo(scene.assignment());
        assertThat(incidentStatus(scene.incident())).isEqualTo("ASSIGNED");
    }

    @Test
    void decliningKeepsTheIncidentAssignedWhileAnotherActiveAssignmentRemains() throws Exception {
        Scene scene = dispatchedScene("dec-keep");
        long helper = responderWithAccount("dec-helper", "water_rescue", 21.4262);
        // Support staffing has no API yet, so add an active SUPPORT assignment in SQL.
        jdbc.sql("""
                INSERT INTO assignment (incident_id, responder_id, assigned_by, assigned_role, ack_deadline_at)
                VALUES (:i, :r, :by, 'SUPPORT', now() + interval '5 minutes')
                """).param("i", scene.incident()).param("r", helper).param("by", userId("admin1")).update();

        decline(scene.assignment(), asResponder(scene.responder()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"));

        assertThat(incidentStatus(scene.incident())).isEqualTo("ASSIGNED");
        String details = jdbc.sql("SELECT details::text FROM incident_log WHERE action = 'ASSIGNMENT_DECLINED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(details, "$.toStatus")).isEqualTo("ASSIGNED");
    }

    // ---------- progress, all the way to RESOLVED ----------

    @Test
    void theFullChainEndsWithTheIncidentResolved() throws Exception {
        Scene scene = dispatchedScene("chain-lg");
        String token = asResponder(scene.responder());

        accept(scene.assignment(), token).andExpect(status().isOk());
        assertThat(incidentStatus(scene.incident())).isEqualTo("ACCEPTED");

        moveTo(scene.assignment(), "EN_ROUTE", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EN_ROUTE"));
        assertThat(assignmentStatus(scene.assignment())).isEqualTo("EN_ROUTE");
        assertThat(incidentStatus(scene.incident())).isEqualTo("EN_ROUTE");

        moveTo(scene.assignment(), "ON_SCENE", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ON_SCENE"));
        assertThat(assignmentStatus(scene.assignment())).isEqualTo("ON_SCENE");
        assertThat(incidentStatus(scene.incident())).isEqualTo("ON_SCENE");

        moveTo(scene.assignment(), "COMPLETED", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.completedAt").isString())
                .andExpect(jsonPath("$.overdue").value(false));

        assertThat(incidentStatus(scene.incident())).isEqualTo("RESOLVED");
        Boolean stamped = jdbc.sql("SELECT resolved_at IS NOT NULL FROM incidents WHERE id = :id")
                .param("id", scene.incident()).query(Boolean.class).single();
        assertThat(stamped).isTrue();

        // The reporter sees the resolution on their own incident, with its timestamp.
        mockMvc.perform(get("/api/v1/incidents/" + scene.incident()).header("Authorization", tourist()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedAt").isString());

        assertThat(auditActions(scene.incident())).containsExactly(
                "ASSIGNMENT_CREATED", "ASSIGNMENT_ACCEPTED",
                "ASSIGNMENT_PROGRESS_UPDATED", "ASSIGNMENT_PROGRESS_UPDATED", "INCIDENT_RESOLVED");
        // Completing produces two events: staff hear about the progress, the reporter about the resolution.
        assertThat(eventTypes(scene.incident())).containsExactly(
                "ASSIGNMENT_CREATED", "ASSIGNMENT_ACCEPTED",
                "ASSIGNMENT_PROGRESS_UPDATED", "ASSIGNMENT_PROGRESS_UPDATED",
                "ASSIGNMENT_PROGRESS_UPDATED", "INCIDENT_RESOLVED");

        String resolved = jdbc.sql("SELECT payload::text FROM domain_event WHERE type = 'INCIDENT_RESOLVED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(resolved, "$.incidentStatus")).isEqualTo("RESOLVED");
        assertThat((String) JsonPath.read(resolved, "$.assignmentStatus")).isEqualTo("COMPLETED");
        assertThat(((Number) JsonPath.read(resolved, "$.reporterUserId")).longValue()).isEqualTo(userId("tourist1"));
        assertThat(((Number) JsonPath.read(resolved, "$.assigneeUserId")).longValue())
                .isEqualTo(accountOfResponder(scene.responder()));
        assertThat(resolved).doesNotContain("location");

        // The responder is free again.
        long next = reportDrowning();
        dispatchOk(next, scene.responder());
    }

    // ---------- refused transitions ----------

    @Test
    void aPendingAssignmentCannotReportProgress() throws Exception {
        Scene scene = dispatchedScene("bad-pending");
        List<Object> before = snapshot(scene);

        for (String target : List.of("EN_ROUTE", "ON_SCENE", "COMPLETED")) {
            moveTo(scene.assignment(), target, asResponder(scene.responder()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("CONFLICT"))
                    .andExpect(jsonPath("$.message").value(containsString("Accept")));
        }
        assertThat(snapshot(scene)).isEqualTo(before);
    }

    @Test
    void stepsCannotBeSkippedRepeatedOrUndone() throws Exception {
        Scene scene = dispatchedScene("bad-steps");
        String token = asResponder(scene.responder());
        accept(scene.assignment(), token).andExpect(status().isOk());

        // ACCEPTED: only EN_ROUTE is next.
        List<Object> accepted = snapshot(scene);
        moveTo(scene.assignment(), "ON_SCENE", token).andExpect(status().isConflict());
        moveTo(scene.assignment(), "COMPLETED", token).andExpect(status().isConflict());
        assertThat(snapshot(scene)).isEqualTo(accepted);

        // Already accepted: a second decision of either kind is refused.
        accept(scene.assignment(), token).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));
        decline(scene.assignment(), token).andExpect(status().isConflict());
        assertThat(snapshot(scene)).isEqualTo(accepted);

        // EN_ROUTE: repeating it, or jumping to COMPLETED, is refused.
        moveTo(scene.assignment(), "EN_ROUTE", token).andExpect(status().isOk());
        List<Object> enRoute = snapshot(scene);
        moveTo(scene.assignment(), "EN_ROUTE", token).andExpect(status().isConflict());
        moveTo(scene.assignment(), "COMPLETED", token).andExpect(status().isConflict());
        assertThat(snapshot(scene)).isEqualTo(enRoute);

        // ON_SCENE: going back is refused.
        moveTo(scene.assignment(), "ON_SCENE", token).andExpect(status().isOk());
        List<Object> onScene = snapshot(scene);
        moveTo(scene.assignment(), "EN_ROUTE", token).andExpect(status().isConflict());
        moveTo(scene.assignment(), "ON_SCENE", token).andExpect(status().isConflict());
        assertThat(snapshot(scene)).isEqualTo(onScene);
    }

    @Test
    void nothingMovesAfterCompleted() throws Exception {
        Scene scene = dispatchedScene("bad-done");
        String token = asResponder(scene.responder());
        accept(scene.assignment(), token).andExpect(status().isOk());
        for (String step : List.of("EN_ROUTE", "ON_SCENE", "COMPLETED")) {
            moveTo(scene.assignment(), step, token).andExpect(status().isOk());
        }
        List<Object> done = snapshot(scene);

        for (String step : List.of("EN_ROUTE", "ON_SCENE", "COMPLETED")) {
            moveTo(scene.assignment(), step, token).andExpect(status().isConflict());
        }
        accept(scene.assignment(), token).andExpect(status().isConflict());
        decline(scene.assignment(), token).andExpect(status().isConflict());
        assertThat(snapshot(scene)).isEqualTo(done);
        assertThat(incidentStatus(scene.incident())).isEqualTo("RESOLVED");
    }

    @Test
    void aDeclinedAssignmentIsFinished() throws Exception {
        Scene scene = dispatchedScene("bad-declined");
        String token = asResponder(scene.responder());
        decline(scene.assignment(), token).andExpect(status().isOk());
        List<Object> declined = snapshot(scene);

        accept(scene.assignment(), token).andExpect(status().isConflict());
        decline(scene.assignment(), token).andExpect(status().isConflict());
        moveTo(scene.assignment(), "EN_ROUTE", token).andExpect(status().isConflict());
        assertThat(snapshot(scene)).isEqualTo(declined);
    }

    @Test
    void aCancelledAssignmentCannotBeAcceptedOrAdvanced() throws Exception {
        Scene scene = dispatchedScene("bad-cancelled");
        cancelByStaff(scene.assignment(), "Sent to another beach");
        List<Object> cancelled = snapshot(scene);
        String token = asResponder(scene.responder());

        accept(scene.assignment(), token).andExpect(status().isConflict());
        decline(scene.assignment(), token).andExpect(status().isConflict());
        moveTo(scene.assignment(), "EN_ROUTE", token).andExpect(status().isConflict());
        assertThat(snapshot(scene)).isEqualTo(cancelled);
    }

    @Test
    void anActionIsRefusedWhenTheIncidentHasMovedOnWithoutIt() throws Exception {
        Scene scene = dispatchedScene("bad-stale");
        // Someone else already changed the incident (for example a resolve by staff).
        jdbc.sql("UPDATE incidents SET status = 'REPORTED' WHERE id = :id").param("id", scene.incident()).update();
        List<Object> before = snapshot(scene);

        accept(scene.assignment(), asResponder(scene.responder()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value(containsString("no longer in the state")));
        assertThat(snapshot(scene)).isEqualTo(before);
        assertThat(assignmentStatus(scene.assignment())).isEqualTo("PENDING");
    }

    // ---------- who may act ----------

    @Test
    void onlyTheAssignedResponderMayActOnAnAssignment() throws Exception {
        Scene scene = dispatchedScene("who-owner");
        String stranger = bearer(account("who-stranger", "RESPONDER"), "RESPONDER");
        String otherResponder = asResponder(responderWithAccount("who-other", "water_rescue", 21.4262));
        List<Object> before = snapshot(scene);

        for (String denied : List.of(stranger, otherResponder)) {
            accept(scene.assignment(), denied)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("FORBIDDEN"));
            decline(scene.assignment(), denied).andExpect(status().isForbidden());
            moveTo(scene.assignment(), "EN_ROUTE", denied).andExpect(status().isForbidden());
        }
        for (String denied : List.of(tourist(), admin(),
                bearer(account("who-coord", "COORDINATOR"), "COORDINATOR"))) {
            accept(scene.assignment(), denied).andExpect(status().isForbidden());
            decline(scene.assignment(), denied).andExpect(status().isForbidden());
            moveTo(scene.assignment(), "EN_ROUTE", denied).andExpect(status().isForbidden());
        }
        accept(scene.assignment(), null).andExpect(status().isUnauthorized());
        moveTo(scene.assignment(), "EN_ROUTE", null).andExpect(status().isUnauthorized());

        assertThat(snapshot(scene)).isEqualTo(before);
        accept(scene.assignment(), asResponder(scene.responder())).andExpect(status().isOk());
    }

    @Test
    void anUnknownAssignmentIsA404NotA403() throws Exception {
        String token = asResponder(responderWithAccount("who-none", "water_rescue", 21.4261));

        accept(999_999, token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
        decline(999_999, token).andExpect(status().isNotFound());
        moveTo(999_999, "EN_ROUTE", token).andExpect(status().isNotFound());
    }

    // ---------- bad bodies ----------

    @Test
    void badDecisionBodiesAreRejectedAndNothingChanges() throws Exception {
        Scene scene = dispatchedScene("body-dec");
        String token = asResponder(scene.responder());
        List<Object> before = snapshot(scene);

        for (String body : List.of("{}", "{\"decision\":null}", "{\"decision\":\"MAYBE\"}",
                "{\"decision\":\"accept\"}", "{\"decision\":\"ACCEPTED\"}", "not json", "")) {
            decision(scene.assignment(), body, token)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        }
        assertThat(snapshot(scene)).isEqualTo(before);
    }

    @Test
    void badProgressBodiesAreRejectedAndNothingChanges() throws Exception {
        Scene scene = dispatchedScene("body-prog");
        String token = asResponder(scene.responder());
        accept(scene.assignment(), token).andExpect(status().isOk());
        List<Object> before = snapshot(scene);

        // PENDING, ACCEPTED, DECLINED and CANCELLED are real assignment statuses but not buttons a responder has.
        for (String body : List.of("{}", "{\"status\":null}", "{\"status\":\"PENDING\"}",
                "{\"status\":\"ACCEPTED\"}", "{\"status\":\"DECLINED\"}", "{\"status\":\"CANCELLED\"}",
                "{\"status\":\"FLYING\"}", "not json")) {
            progress(scene.assignment(), body, token)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        }
        assertThat(snapshot(scene)).isEqualTo(before);
    }
}