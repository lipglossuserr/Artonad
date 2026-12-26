package com.artonad.assignment;

import com.artonad.support.AbstractApiTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AssignmentDispatchApiTest extends AbstractApiTest {

    private static final String DROWNING = """
            {"type":"DROWNING","peopleCount":2,"location":{"lat":21.4260,"lng":91.9710}}""";

    // ---------- helpers ----------

    private String admin()   { return bearer(userId("admin1"), "ADMIN"); }
    private String tourist() { return bearer(userId("tourist1"), "TOURIST"); }

    private long reportDrowning() throws Exception {
        String json = mockMvc.perform(post("/api/v1/incidents")
                        .header("Authorization", tourist())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(DROWNING))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private ResultActions dispatch(long incidentId, long responderId, String authorization) throws Exception {
        var request = post("/api/v1/incidents/" + incidentId + "/assignments")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"responderId\": " + responderId + "}");
        if (authorization != null) request.header("Authorization", authorization);
        return mockMvc.perform(request);
    }

    private long dispatchOk(long incidentId, long responderId, String authorization) throws Exception {
        String json = dispatch(incidentId, responderId, authorization)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private String incidentStatus(long id) {
        return jdbc.sql("SELECT status FROM incidents WHERE id = :id").param("id", id).query(String.class).single();
    }

    private long rows(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private long accountOfResponder(long responderId) {
        return jdbc.sql("SELECT user_id FROM responders WHERE id = :id").param("id", responderId)
                .query(Long.class).single();
    }

    // ---------- the happy path ----------

    @Test
    void staffDispatchAnEligibleResponder() throws Exception {
        long responder = responderWithAccount("disp-lg", "water_rescue", 21.4261);
        long incident = reportDrowning();

        dispatch(incident, responder, admin())
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/api/v1/assignments/")))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.incidentId").value(incident))
                .andExpect(jsonPath("$.responderId").value(responder))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.assignedAt").isString())
                .andExpect(jsonPath("$.ackDeadlineAt").isString())
                .andExpect(jsonPath("$.acknowledgedAt").value(nullValue()))
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.overdue").value(false));

        assertThat(incidentStatus(incident)).isEqualTo("ASSIGNED");
        Long minutes = jdbc.sql("""
                        SELECT EXTRACT(EPOCH FROM (ack_deadline_at - assigned_at))::bigint / 60
                        FROM assignment WHERE incident_id = :i
                        """).param("i", incident).query(Long.class).single();
        assertThat(minutes).isEqualTo(5L);                       // the response rule's timeout
        Long by = jdbc.sql("SELECT assigned_by FROM assignment WHERE incident_id = :i")
                .param("i", incident).query(Long.class).single();
        assertThat(by).isEqualTo(userId("admin1"));
    }

    @Test
    void dispatchWritesTheAuditLogAndTheOutboxEventInTheSameTransaction() throws Exception {
        long responder = responderWithAccount("audit-lg", "water_rescue", 21.4261);
        long incident = reportDrowning();
        long assignment = dispatchOk(incident, responder, admin());

        assertThat(rows("incident_log")).isEqualTo(1);
        String details = jdbc.sql("SELECT details::text FROM incident_log WHERE incident_id = :i")
                .param("i", incident).query(String.class).single();
        assertThat((String) JsonPath.read(details, "$.fromStatus")).isEqualTo("REPORTED");
        assertThat((String) JsonPath.read(details, "$.toStatus")).isEqualTo("ASSIGNED");
        assertThat(((Number) JsonPath.read(details, "$.assignmentId")).longValue()).isEqualTo(assignment);
        Long actor = jdbc.sql("SELECT user_id FROM incident_log WHERE incident_id = :i")
                .param("i", incident).query(Long.class).single();
        assertThat(actor).isEqualTo(userId("admin1"));
        String action = jdbc.sql("SELECT action FROM incident_log WHERE incident_id = :i")
                .param("i", incident).query(String.class).single();
        assertThat(action).isEqualTo("ASSIGNMENT_CREATED");

        assertThat(rows("domain_event")).isEqualTo(1);
        String payload = jdbc.sql("SELECT payload::text FROM domain_event WHERE assignment_id = :a")
                .param("a", assignment).query(String.class).single();
        assertThat((String) JsonPath.read(payload, "$.assignmentStatus")).isEqualTo("PENDING");
        assertThat((String) JsonPath.read(payload, "$.incidentStatus")).isEqualTo("ASSIGNED");
        assertThat(((Number) JsonPath.read(payload, "$.assigneeUserId")).longValue())
                .isEqualTo(accountOfResponder(responder));
        assertThat(((Number) JsonPath.read(payload, "$.reporterUserId")).longValue())
                .isEqualTo(userId("tourist1"));
        assertThat(payload).doesNotContain("location");          // no places or victim details in events

        String type = jdbc.sql("SELECT type FROM domain_event WHERE assignment_id = :a")
                .param("a", assignment).query(String.class).single();
        Boolean unprocessed = jdbc.sql("SELECT processed_at IS NULL FROM domain_event WHERE assignment_id = :a")
                .param("a", assignment).query(Boolean.class).single();
        assertThat(type).isEqualTo("ASSIGNMENT_CREATED");
        assertThat(unprocessed).isTrue();
    }

    // ---------- who may dispatch ----------

    @Test
    void onlyStaffMayDispatch() throws Exception {
        long responder = responderWithAccount("guard-lg", "water_rescue", 21.4261);
        long incident = reportDrowning();

        for (String denied : List.of(tourist(), bearer(account("guard-resp", "RESPONDER"), "RESPONDER"))) {
            dispatch(incident, responder, denied)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("FORBIDDEN"));
        }
        dispatch(incident, responder, null).andExpect(status().isUnauthorized());
        assertThat(rows("assignment")).isZero();

        dispatchOk(incident, responder, bearer(account("guard-coord", "COORDINATOR"), "COORDINATOR"));
    }

    // ---------- refusals ----------

    @Test
    void anIneligibleResponderGets409AndNothingIsWritten() throws Exception {
        long offDuty = responderWithAccount("inel-off", "water_rescue", 21.4261);
        jdbc.sql("UPDATE responders SET available = FALSE WHERE id = :id").param("id", offDuty).update();

        long unlinked = jdbc.sql("""
                        INSERT INTO responders (name, role, available, lat, lng)
                        VALUES ('inel-unlinked', 'LIFEGUARD', TRUE, 21.4261, 91.971) RETURNING id
                        """).query(Long.class).single();
        jdbc.sql("INSERT INTO responder_capability (responder_id, capability_code) VALUES (:id, 'water_rescue')")
                .param("id", unlinked).update();

        long wrongSkill = responderWithAccount("inel-fire", "firefighting", 21.4261);
        long tooFar = responderWithAccount("inel-far", "water_rescue", 21.4760);   // about 5.5 km away
        long incident = reportDrowning();

        for (long candidate : new long[]{offDuty, unlinked, wrongSkill, tooFar}) {
            dispatch(incident, candidate, admin())
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("CONFLICT"));
        }
        assertThat(incidentStatus(incident)).isEqualTo("REPORTED");
        assertThat(rows("assignment")).isZero();
        assertThat(rows("incident_log")).isZero();
        assertThat(rows("domain_event")).isZero();
    }

    @Test
    void anIncidentWithAnActiveAssignmentRejectsASecondDispatch() throws Exception {
        long first = responderWithAccount("twice-1", "water_rescue", 21.4261);
        long second = responderWithAccount("twice-2", "water_rescue", 21.4262);
        long incident = reportDrowning();
        dispatchOk(incident, first, admin());

        dispatch(incident, second, admin())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));
        assertThat(rows("assignment")).isEqualTo(1);
    }

    @Test
    void aBusyResponderCannotBeDispatchedToAnotherIncident() throws Exception {
        long responder = responderWithAccount("busy-lg", "water_rescue", 21.4261);
        long incidentA = reportDrowning();
        long incidentB = reportDrowning();
        dispatchOk(incidentA, responder, admin());

        dispatch(incidentB, responder, admin()).andExpect(status().isConflict());
        assertThat(incidentStatus(incidentB)).isEqualTo("REPORTED");
        assertThat(rows("assignment")).isEqualTo(1);
    }

    @Test
    void aResolvedIncidentCannotBeDispatched() throws Exception {
        long responder = responderWithAccount("done-lg", "water_rescue", 21.4261);
        long incident = reportDrowning();
        jdbc.sql("UPDATE incidents SET status = 'RESOLVED', resolved_at = now() WHERE id = :id")
                .param("id", incident).update();

        dispatch(incident, responder, admin()).andExpect(status().isConflict());
        assertThat(rows("assignment")).isZero();
    }

    @Test
    void unknownIdsAndABadBodyAreReportedClearly() throws Exception {
        long responder = responderWithAccount("ids-lg", "water_rescue", 21.4261);
        long incident = reportDrowning();

        dispatch(999_999, responder, admin())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
        dispatch(incident, 999_999, admin())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        mockMvc.perform(post("/api/v1/incidents/" + incident + "/assignments")
                        .header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
    }

    // ---------- reading ----------

    @Test
    void historyIsNewestFirstAndStaffOnly() throws Exception {
        long first = responderWithAccount("hist-1", "water_rescue", 21.4261);
        long second = responderWithAccount("hist-2", "water_rescue", 21.4262);
        long incident = reportDrowning();
        dispatchOk(incident, first, admin());

        // The first responder declines. The decline API arrives in the next phase, so do it in SQL.
        jdbc.sql("UPDATE assignment SET status = 'DECLINED', acknowledged_at = now() WHERE incident_id = :i")
                .param("i", incident).update();
        jdbc.sql("UPDATE incidents SET status = 'REPORTED' WHERE id = :i").param("i", incident).update();
        dispatchOk(incident, second, admin());

        mockMvc.perform(get("/api/v1/incidents/" + incident + "/assignments").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].responderId").value(second))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[1].responderId").value(first))
                .andExpect(jsonPath("$[1].status").value("DECLINED"))
                .andExpect(jsonPath("$[1].acknowledgedAt").isString());

        mockMvc.perform(get("/api/v1/incidents/" + incident + "/assignments").header("Authorization", tourist()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/incidents/999999/assignments").header("Authorization", admin()))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAssignmentCanBeReadByStaffAndByTheAssignedResponderOnly() throws Exception {
        long responder = responderWithAccount("detail-lg", "water_rescue", 21.4261);
        long incident = reportDrowning();
        long assignment = dispatchOk(incident, responder, admin());
        String path = "/api/v1/assignments/" + assignment;

        for (String allowed : List.of(admin(),
                bearer(account("detail-coord", "COORDINATOR"), "COORDINATOR"),
                bearer(accountOfResponder(responder), "RESPONDER"))) {
            mockMvc.perform(get(path).header("Authorization", allowed))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(assignment));
        }
        for (String denied : List.of(bearer(account("detail-other", "RESPONDER"), "RESPONDER"), tourist())) {
            mockMvc.perform(get(path).header("Authorization", denied))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("FORBIDDEN"));
        }
        mockMvc.perform(get("/api/v1/assignments/999999").header("Authorization", admin()))
                .andExpect(status().isNotFound());
    }
}