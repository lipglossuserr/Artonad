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
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 2, Dev 1, Phase 6: what staff do to a running assignment.
 * POST /assignments/{id}/cancel and POST /assignments/{id}/reassign.
 *
 * Real PostGIS, real security filter chain, real JWTs (see AbstractApiTest).
 */
class AssignmentStaffApiTest extends AbstractApiTest {

    private static final String DROWNING = """
            {"type":"DROWNING","peopleCount":2,"location":{"lat":21.4260,"lng":91.9710}}""";

    private static final List<String> STAGES = List.of("PENDING", "ACCEPTED", "EN_ROUTE", "ON_SCENE");

    // ---------- helpers ----------

    private String admin()       { return bearer(userId("admin1"), "ADMIN"); }
    private String coordinator() { return bearer(account("staff-coord", "COORDINATOR"), "COORDINATOR"); }
    private String tourist()     { return bearer(userId("tourist1"), "TOURIST"); }

    private long accountOf(long responderId) {
        return jdbc.sql("SELECT user_id FROM responders WHERE id = :id").param("id", responderId)
                .query(Long.class).single();
    }

    private String asResponder(long responderId) { return bearer(accountOf(responderId), "RESPONDER"); }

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

    private record Scene(long responder, long incident, long assignment) {}

    private Scene dispatchedScene(String name) throws Exception {
        long responder = responderWithAccount(name, "water_rescue", 21.4261);
        long incident = reportDrowning();
        return new Scene(responder, incident, dispatchOk(incident, responder));
    }

    /** Walks the responder's side of the assignment up to the given status. */
    private void advanceTo(Scene scene, String stage) throws Exception {
        String token = asResponder(scene.responder());
        int target = STAGES.indexOf(stage);
        if (target >= 1) {
            mockMvc.perform(post("/api/v1/assignments/" + scene.assignment() + "/decision")
                            .header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"decision\":\"ACCEPT\"}"))
                    .andExpect(status().isOk());
        }
        for (int i = 2; i <= target; i++) {
            moveTo(scene.assignment(), STAGES.get(i), token).andExpect(status().isOk());
        }
    }

    private ResultActions moveTo(long assignmentId, String target, String authorization) throws Exception {
        return mockMvc.perform(patch("/api/v1/assignments/" + assignmentId + "/status")
                .header("Authorization", authorization).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + target + "\"}"));
    }

    private ResultActions accept(long assignmentId, String authorization) throws Exception {
        return mockMvc.perform(post("/api/v1/assignments/" + assignmentId + "/decision")
                .header("Authorization", authorization).contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"ACCEPT\"}"));
    }

    private ResultActions cancelRaw(long assignmentId, String body, String authorization) throws Exception {
        var request = post("/api/v1/assignments/" + assignmentId + "/cancel")
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (authorization != null) request.header("Authorization", authorization);
        return mockMvc.perform(request);
    }

    private ResultActions cancel(long assignmentId, String reason, String authorization) throws Exception {
        return cancelRaw(assignmentId, "{\"reason\":\"" + reason + "\"}", authorization);
    }

    private ResultActions reassignRaw(long assignmentId, String body, String authorization) throws Exception {
        var request = post("/api/v1/assignments/" + assignmentId + "/reassign")
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (authorization != null) request.header("Authorization", authorization);
        return mockMvc.perform(request);
    }

    private ResultActions reassign(long assignmentId, long responderId, String reason, String authorization)
            throws Exception {
        return reassignRaw(assignmentId,
                "{\"responderId\":" + responderId + ",\"reason\":\"" + reason + "\"}", authorization);
    }

    private long reassignOk(long assignmentId, long responderId, String reason) throws Exception {
        String json = reassign(assignmentId, responderId, reason, admin())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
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

    /** What a refused request must leave untouched. */
    private List<Object> snapshot(Scene scene) {
        return List.of(rows("incident_log"), rows("domain_event"), rows("assignment"),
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

    // ================= cancel =================

    @Test
    void staffCanCancelAPendingAssignmentAndTheIncidentIsReportedAgain() throws Exception {
        Scene scene = dispatchedScene("cx-basic");

        cancel(scene.assignment(), "  Sent to the wrong beach  ", admin())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(scene.assignment()))
                .andExpect(jsonPath("$.incidentId").value(scene.incident()))
                .andExpect(jsonPath("$.responderId").value(scene.responder()))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.acknowledgedAt").value(nullValue()))
                .andExpect(jsonPath("$.overdue").value(false));

        assertThat(assignmentStatus(scene.assignment())).isEqualTo("CANCELLED");
        assertThat(incidentStatus(scene.incident())).isEqualTo("REPORTED");
        String stored = jdbc.sql("SELECT cancellation_reason FROM assignment WHERE assignment_id = :id")
                .param("id", scene.assignment()).query(String.class).single();
        assertThat(stored).isEqualTo("Sent to the wrong beach");   // trimmed

        // The reservation is released: the responder is a candidate again and can be dispatched again.
        String recommendations = mockMvc.perform(get("/api/v1/incidents/" + scene.incident() + "/recommendations")
                        .header("Authorization", admin()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Number> ids = JsonPath.read(recommendations, "$[*].id");
        assertThat(ids).extracting(Number::longValue).contains(scene.responder());
        long again = dispatchOk(scene.incident(), scene.responder());
        assertThat(again).isNotEqualTo(scene.assignment());
    }

    @Test
    void cancellingWritesTheAuditRowWithTheReasonAndTheOutboxEventWithout() throws Exception {
        Scene scene = dispatchedScene("cx-audit");

        cancel(scene.assignment(), "Responder reported a flat tyre", coordinator()).andExpect(status().isOk());

        assertThat(auditActions(scene.incident())).containsExactly("ASSIGNMENT_CREATED", "ASSIGNMENT_CANCELLED");
        String details = jdbc.sql("SELECT details::text FROM incident_log WHERE action = 'ASSIGNMENT_CANCELLED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(details, "$.reason")).isEqualTo("Responder reported a flat tyre");
        assertThat((String) JsonPath.read(details, "$.fromStatus")).isEqualTo("ASSIGNED");
        assertThat((String) JsonPath.read(details, "$.toStatus")).isEqualTo("REPORTED");
        assertThat((String) JsonPath.read(details, "$.assignmentStatus")).isEqualTo("CANCELLED");
        assertThat(((Number) JsonPath.read(details, "$.assignmentId")).longValue()).isEqualTo(scene.assignment());
        Long actor = jdbc.sql("SELECT user_id FROM incident_log WHERE action = 'ASSIGNMENT_CANCELLED'")
                .query(Long.class).single();
        assertThat(actor).isEqualTo(userId("staff-coord"));

        assertThat(eventTypes(scene.incident())).containsExactly("ASSIGNMENT_CREATED", "ASSIGNMENT_CANCELLED");
        String payload = jdbc.sql("SELECT payload::text FROM domain_event WHERE type = 'ASSIGNMENT_CANCELLED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(payload, "$.assignmentStatus")).isEqualTo("CANCELLED");
        assertThat((String) JsonPath.read(payload, "$.incidentStatus")).isEqualTo("REPORTED");
        // Dev2 alerts the person who LOST the assignment, and nobody else needs the free text.
        assertThat(((Number) JsonPath.read(payload, "$.assigneeUserId")).longValue())
                .isEqualTo(accountOf(scene.responder()));
        assertThat(((Number) JsonPath.read(payload, "$.reporterUserId")).longValue()).isEqualTo(userId("tourist1"));
        assertThat(payload).doesNotContain("reason").doesNotContain("location");
    }

    @Test
    void anActiveAssignmentCanBeCancelledAtEveryStageAndTheResponderIsLockedOut() throws Exception {
        for (String stage : STAGES) {
            Scene scene = dispatchedScene("cx-stage-" + stage.toLowerCase().replace('_', '-'));
            advanceTo(scene, stage);

            cancel(scene.assignment(), "Cancelled while " + stage, admin())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"));

            assertThat(assignmentStatus(scene.assignment())).as(stage).isEqualTo("CANCELLED");
            assertThat(incidentStatus(scene.incident())).as(stage).isEqualTo("REPORTED");

            String token = asResponder(scene.responder());
            accept(scene.assignment(), token).andExpect(status().isConflict());
            moveTo(scene.assignment(), "EN_ROUTE", token).andExpect(status().isConflict());
            moveTo(scene.assignment(), "COMPLETED", token).andExpect(status().isConflict());
            mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", token))
                    .andExpect(jsonPath("$[0].status").value("CANCELLED"));
        }
    }

    @Test
    void cancellingKeepsTheIncidentAssignedWhileAnotherActiveAssignmentRemains() throws Exception {
        Scene scene = dispatchedScene("cx-keep");
        long helper = responderWithAccount("cx-helper", "water_rescue", 21.4262);
        // Support staffing has no API yet, so add an active SUPPORT assignment in SQL.
        jdbc.sql("""
                INSERT INTO assignment (incident_id, responder_id, assigned_by, assigned_role, ack_deadline_at)
                VALUES (:i, :r, :by, 'SUPPORT', now() + interval '5 minutes')
                """).param("i", scene.incident()).param("r", helper).param("by", userId("admin1")).update();

        cancel(scene.assignment(), "Swap the lead", admin()).andExpect(status().isOk());

        assertThat(incidentStatus(scene.incident())).isEqualTo("ASSIGNED");
        String details = jdbc.sql("SELECT details::text FROM incident_log WHERE action = 'ASSIGNMENT_CANCELLED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(details, "$.toStatus")).isEqualTo("ASSIGNED");
    }

    @Test
    void aFinishedAssignmentCannotBeCancelled() throws Exception {
        Scene completed = dispatchedScene("cx-done");
        advanceTo(completed, "ON_SCENE");
        moveTo(completed.assignment(), "COMPLETED", asResponder(completed.responder())).andExpect(status().isOk());

        Scene declined = dispatchedScene("cx-declined");
        mockMvc.perform(post("/api/v1/assignments/" + declined.assignment() + "/decision")
                        .header("Authorization", asResponder(declined.responder()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"DECLINE\"}"))
                .andExpect(status().isOk());

        Scene cancelled = dispatchedScene("cx-twice");
        cancel(cancelled.assignment(), "First time", admin()).andExpect(status().isOk());

        for (Scene scene : List.of(completed, declined, cancelled)) {
            List<Object> before = snapshot(scene);
            cancel(scene.assignment(), "Too late", admin())
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("CONFLICT"))
                    .andExpect(jsonPath("$.message").value(containsString("can no longer be cancelled")));
            assertThat(snapshot(scene)).isEqualTo(before);
        }
        assertThat(incidentStatus(completed.incident())).isEqualTo("RESOLVED");
    }

    @Test
    void aNonBlankReasonIsRequired() throws Exception {
        Scene scene = dispatchedScene("cx-reason");
        List<Object> before = snapshot(scene);
        String tooLong = "x".repeat(501);

        for (String body : List.of("{}", "{\"reason\":null}", "{\"reason\":\"\"}", "{\"reason\":\"   \"}",
                "{\"reason\":\"" + tooLong + "\"}", "not json", "")) {
            cancelRaw(scene.assignment(), body, admin())
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        }
        assertThat(snapshot(scene)).isEqualTo(before);
        assertThat(assignmentStatus(scene.assignment())).isEqualTo("PENDING");
    }

    @Test
    void onlyStaffMayCancel() throws Exception {
        Scene scene = dispatchedScene("cx-staff");
        List<Object> before = snapshot(scene);
        String otherResponder = asResponder(responderWithAccount("cx-other", "water_rescue", 21.4262));

        for (String denied : List.of(tourist(), asResponder(scene.responder()), otherResponder)) {
            cancel(scene.assignment(), "Not allowed", denied)
                    .andExpect(status().isForbidden());
        }
        cancel(scene.assignment(), "No token", null).andExpect(status().isUnauthorized());
        assertThat(snapshot(scene)).isEqualTo(before);

        cancel(scene.assignment(), "A coordinator may", coordinator()).andExpect(status().isOk());
    }

    @Test
    void cancellingAnUnknownAssignmentIs404() throws Exception {
        cancel(999_999, "Nobody", admin())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    // ================= reassign =================

    @Test
    void reassigningCancelsTheOldAssignmentAndCreatesANewPendingOne() throws Exception {
        Scene scene = dispatchedScene("rx-from");
        advanceTo(scene, "EN_ROUTE");
        long target = responderWithAccount("rx-to", "water_rescue", 21.4262);

        String json = reassign(scene.assignment(), target, "A closer lifeguard is free", admin())
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/api/v1/assignments/")))
                .andExpect(jsonPath("$.responderId").value(target))
                .andExpect(jsonPath("$.incidentId").value(scene.incident()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.ackDeadlineAt").isString())
                .andExpect(jsonPath("$.acknowledgedAt").value(nullValue()))
                .andExpect(jsonPath("$.overdue").value(false))
                .andReturn().getResponse().getContentAsString();
        long created = ((Number) JsonPath.read(json, "$.id")).longValue();
        assertThat(created).isNotEqualTo(scene.assignment());

        assertThat(assignmentStatus(scene.assignment())).isEqualTo("CANCELLED");
        assertThat(assignmentStatus(created)).isEqualTo("PENDING");
        assertThat(incidentStatus(scene.incident())).isEqualTo("ASSIGNED");   // "Reassign sets ASSIGNED"
        String stored = jdbc.sql("SELECT cancellation_reason FROM assignment WHERE assignment_id = :id")
                .param("id", scene.assignment()).query(String.class).single();
        assertThat(stored).isEqualTo("A closer lifeguard is free");

        // History, newest first: the new PENDING one on top of the CANCELLED one.
        mockMvc.perform(get("/api/v1/incidents/" + scene.incident() + "/assignments").header("Authorization", admin()))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(created))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[1].id").value(scene.assignment()))
                .andExpect(jsonPath("$[1].status").value("CANCELLED"));

        // Each responder sees their own side of it.
        mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", asResponder(scene.responder())))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"));
        mockMvc.perform(get("/api/v1/assignments/me").header("Authorization", asResponder(target)))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(created))
                .andExpect(jsonPath("$[0].status").value("PENDING"));
        accept(scene.assignment(), asResponder(scene.responder())).andExpect(status().isConflict());
        accept(created, asResponder(target)).andExpect(status().isOk());
        assertThat(incidentStatus(scene.incident())).isEqualTo("ACCEPTED");
    }

    @Test
    void reassigningWritesTwoAuditRowsAndTwoEventsInTheRightOrder() throws Exception {
        Scene scene = dispatchedScene("rx-audit-from");
        advanceTo(scene, "ACCEPTED");
        long target = responderWithAccount("rx-audit-to", "water_rescue", 21.4262);

        long created = reassignOk(scene.assignment(), target, "Closer lifeguard");

        assertThat(auditActions(scene.incident())).containsExactly(
                "ASSIGNMENT_CREATED", "ASSIGNMENT_ACCEPTED", "ASSIGNMENT_CANCELLED", "ASSIGNMENT_CREATED");
        assertThat(eventTypes(scene.incident())).containsExactly(
                "ASSIGNMENT_CREATED", "ASSIGNMENT_ACCEPTED", "ASSIGNMENT_CANCELLED", "ASSIGNMENT_CREATED");

        String cancelled = jdbc.sql("SELECT details::text FROM incident_log WHERE action = 'ASSIGNMENT_CANCELLED'")
                .query(String.class).single();
        assertThat((String) JsonPath.read(cancelled, "$.reason")).isEqualTo("Closer lifeguard");
        assertThat(((Number) JsonPath.read(cancelled, "$.assignmentId")).longValue()).isEqualTo(scene.assignment());
        assertThat(((Number) JsonPath.read(cancelled, "$.replacedByAssignmentId")).longValue()).isEqualTo(created);
        assertThat((String) JsonPath.read(cancelled, "$.fromStatus")).isEqualTo("ACCEPTED");

        // The creation is the second row with that action; it carries the incident's real change.
        String createdDetails = jdbc.sql("""
                SELECT details::text FROM incident_log
                WHERE action = 'ASSIGNMENT_CREATED' ORDER BY log_id DESC LIMIT 1
                """).query(String.class).single();
        assertThat(((Number) JsonPath.read(createdDetails, "$.assignmentId")).longValue()).isEqualTo(created);
        assertThat(((Number) JsonPath.read(createdDetails, "$.replacesAssignmentId")).longValue())
                .isEqualTo(scene.assignment());
        assertThat((String) JsonPath.read(createdDetails, "$.fromStatus")).isEqualTo("ACCEPTED");
        assertThat((String) JsonPath.read(createdDetails, "$.toStatus")).isEqualTo("ASSIGNED");
        assertThat((String) JsonPath.read(createdDetails, "$.assignmentStatus")).isEqualTo("PENDING");

        // Dev2 alerts the old assignee about the cancellation and the new assignee about the creation.
        List<String> payloads = jdbc.sql("""
                SELECT payload::text FROM domain_event
                WHERE type IN ('ASSIGNMENT_CANCELLED', 'ASSIGNMENT_CREATED') AND assignment_id IN (:oldId, :newId)
                ORDER BY event_id
                """).param("oldId", scene.assignment()).param("newId", created).query(String.class).list();
        assertThat(payloads).hasSize(3);   // the first creation, the cancellation, the new creation
        String cancelPayload = payloads.get(1);
        String createPayload = payloads.get(2);
        assertThat(((Number) JsonPath.read(cancelPayload, "$.assigneeUserId")).longValue())
                .isEqualTo(accountOf(scene.responder()));
        assertThat(((Number) JsonPath.read(createPayload, "$.assigneeUserId")).longValue())
                .isEqualTo(accountOf(target));
        assertThat(((Number) JsonPath.read(cancelPayload, "$.reporterUserId")).longValue())
                .isEqualTo(userId("tourist1"));
        assertThat((String) JsonPath.read(createPayload, "$.incidentStatus")).isEqualTo("ASSIGNED");
        assertThat(cancelPayload).doesNotContain("reason").doesNotContain("location");
        assertThat(createPayload).doesNotContain("reason").doesNotContain("location");
    }

    @Test
    void aFailedReassignmentChangesNothingSoTheOldResponderStaysAssigned() throws Exception {
        Scene scene = dispatchedScene("rx-atomic");
        advanceTo(scene, "EN_ROUTE");

        long offDuty = responderWithAccount("rx-off", "water_rescue", 21.4262);
        jdbc.sql("UPDATE responders SET available = FALSE WHERE id = :id").param("id", offDuty).update();
        long wrongSkill = responderWithAccount("rx-fire", "firefighting", 21.4262);
        long tooFar = responderWithAccount("rx-far", "water_rescue", 21.4760);
        long unlinked = jdbc.sql("""
                INSERT INTO responders (name, role, available, lat, lng)
                VALUES ('rx-unlinked', 'LIFEGUARD', TRUE, 21.4262, 91.971) RETURNING id
                """).query(Long.class).single();
        jdbc.sql("INSERT INTO responder_capability (responder_id, capability_code) VALUES (:id, 'water_rescue')")
                .param("id", unlinked).update();
        // Busy: dispatched to another incident.
        long busy = responderWithAccount("rx-busy", "water_rescue", 21.4263);
        dispatchOk(reportDrowning(), busy);

        List<Object> before = snapshot(scene);
        for (long candidate : new long[]{offDuty, wrongSkill, tooFar, unlinked, busy}) {
            reassign(scene.assignment(), candidate, "Try this one", admin())
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("CONFLICT"));
            assertThat(snapshot(scene)).isEqualTo(before);
        }
        assertThat(assignmentStatus(scene.assignment())).isEqualTo("EN_ROUTE");
        assertThat(incidentStatus(scene.incident())).isEqualTo("EN_ROUTE");
        Boolean noReason = jdbc.sql("SELECT cancellation_reason IS NULL FROM assignment WHERE assignment_id = :id")
                .param("id", scene.assignment()).query(Boolean.class).single();
        assertThat(noReason).isTrue();
    }

    @Test
    void reassigningToTheSameResponderOrAnUnknownOneIsRefused() throws Exception {
        Scene scene = dispatchedScene("rx-same");
        List<Object> before = snapshot(scene);

        reassign(scene.assignment(), scene.responder(), "Same person", admin())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("already holds")));
        reassign(scene.assignment(), 999_999, "Nobody", admin())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        assertThat(snapshot(scene)).isEqualTo(before);
    }

    @Test
    void onlyAnActiveAssignmentCanBeReassigned() throws Exception {
        long target = responderWithAccount("rx-fin-to", "water_rescue", 21.4262);

        Scene completed = dispatchedScene("rx-fin-done");
        advanceTo(completed, "ON_SCENE");
        moveTo(completed.assignment(), "COMPLETED", asResponder(completed.responder())).andExpect(status().isOk());

        Scene cancelled = dispatchedScene("rx-fin-cancelled");
        cancel(cancelled.assignment(), "Cancelled first", admin()).andExpect(status().isOk());

        Scene declined = dispatchedScene("rx-fin-declined");
        mockMvc.perform(post("/api/v1/assignments/" + declined.assignment() + "/decision")
                        .header("Authorization", asResponder(declined.responder()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"DECLINE\"}"))
                .andExpect(status().isOk());

        for (Scene scene : List.of(completed, cancelled, declined)) {
            List<Object> before = snapshot(scene);
            reassign(scene.assignment(), target, "Too late", admin())
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(containsString("can no longer be reassigned")));
            assertThat(snapshot(scene)).isEqualTo(before);
        }
    }

    @Test
    void aResolvedIncidentCannotBeReassigned() throws Exception {
        Scene scene = dispatchedScene("rx-resolved");
        long target = responderWithAccount("rx-resolved-to", "water_rescue", 21.4262);
        // An inconsistent leftover (active assignment on a resolved incident): staff may cancel it, not reassign it.
        jdbc.sql("UPDATE incidents SET status = 'RESOLVED', resolved_at = now() WHERE id = :id")
                .param("id", scene.incident()).update();
        List<Object> before = snapshot(scene);

        reassign(scene.assignment(), target, "Too late", admin())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("already resolved")));
        assertThat(snapshot(scene)).isEqualTo(before);

        cancel(scene.assignment(), "Free the responder", admin()).andExpect(status().isOk());
        assertThat(assignmentStatus(scene.assignment())).isEqualTo("CANCELLED");
        assertThat(incidentStatus(scene.incident())).isEqualTo("RESOLVED");   // a resolved incident stays resolved
    }

    @Test
    void reassignNeedsAResponderAndANonBlankReason() throws Exception {
        Scene scene = dispatchedScene("rx-body");
        long target = responderWithAccount("rx-body-to", "water_rescue", 21.4262);
        List<Object> before = snapshot(scene);

        for (String body : List.of("{}", "{\"responderId\":" + target + "}",
                "{\"reason\":\"No responder\"}",
                "{\"responderId\":" + target + ",\"reason\":\"\"}",
                "{\"responderId\":" + target + ",\"reason\":\"   \"}",
                "{\"responderId\":null,\"reason\":\"x\"}",
                "{\"responderId\":\"abc\",\"reason\":\"x\"}",
                "not json", "")) {
            reassignRaw(scene.assignment(), body, admin())
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        }
        assertThat(snapshot(scene)).isEqualTo(before);
    }

    @Test
    void onlyStaffMayReassign() throws Exception {
        Scene scene = dispatchedScene("rx-staff");
        long target = responderWithAccount("rx-staff-to", "water_rescue", 21.4262);
        List<Object> before = snapshot(scene);

        for (String denied : List.of(tourist(), asResponder(scene.responder()), asResponder(target))) {
            reassign(scene.assignment(), target, "Not allowed", denied).andExpect(status().isForbidden());
        }
        reassign(scene.assignment(), target, "No token", null).andExpect(status().isUnauthorized());
        assertThat(snapshot(scene)).isEqualTo(before);

        reassign(scene.assignment(), target, "A coordinator may", coordinator()).andExpect(status().isCreated());
    }

    @Test
    void reassigningAnUnknownAssignmentIs404() throws Exception {
        long target = responderWithAccount("rx-404-to", "water_rescue", 21.4262);

        reassign(999_999, target, "Nobody", admin())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void aReassignedAssignmentCanBeReassignedAgainButNotTheCancelledOne() throws Exception {
        Scene scene = dispatchedScene("rx-chain-a");
        long second = responderWithAccount("rx-chain-b", "water_rescue", 21.4262);
        long third = responderWithAccount("rx-chain-c", "water_rescue", 21.4263);

        long toSecond = reassignOk(scene.assignment(), second, "First swap");
        long toThird = reassignOk(toSecond, third, "Second swap");
        reassign(scene.assignment(), third, "The old one is gone", admin()).andExpect(status().isConflict());

        assertThat(assignmentStatus(scene.assignment())).isEqualTo("CANCELLED");
        assertThat(assignmentStatus(toSecond)).isEqualTo("CANCELLED");
        assertThat(assignmentStatus(toThird)).isEqualTo("PENDING");
        assertThat(jdbc.sql("SELECT count(*) FROM assignment WHERE incident_id = :i AND status = 'PENDING'")
                .param("i", scene.incident()).query(Long.class).single()).isEqualTo(1L);
        assertThat(incidentStatus(scene.incident())).isEqualTo("ASSIGNED");
    }
}