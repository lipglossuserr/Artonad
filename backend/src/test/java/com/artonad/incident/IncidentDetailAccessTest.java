package com.artonad.incident;

import com.artonad.common.CurrentUser;
import com.artonad.incident.dto.IncidentResponse;
import com.artonad.support.AbstractApiTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 2, Dev 1, Phase 5: "own-detail access" for responders.
 *
 * A responder may read an incident they are assigned to (pending, in progress or completed),
 * but not one they declined, lost to a cancellation, or were never given.
 *
 * This test calls IncidentService.getForUser directly. The rule lives in the service, and on this
 * branch SecurityConfig still lets only ADMIN and TOURIST through GET /incidents/{id}: the RESPONDER
 * route rule arrives with Dev2's integration branch. After that merge an HTTP-level test of the same rule
 * can be added next to IncidentApiSecurityTest.
 */
class IncidentDetailAccessTest extends AbstractApiTest {

    private static final String DROWNING = """
            {"type":"DROWNING","peopleCount":2,"location":{"lat":21.4260,"lng":91.9710}}""";

    @Autowired IncidentService service;

    // ---------- helpers ----------

    private String admin()   { return bearer(userId("admin1"), "ADMIN"); }
    private String tourist() { return bearer(userId("tourist1"), "TOURIST"); }

    private long accountOf(long responderId) {
        return jdbc.sql("SELECT user_id FROM responders WHERE id = :id").param("id", responderId)
                .query(Long.class).single();
    }

    private CurrentUser responder(long responderId) { return new CurrentUser(accountOf(responderId), "RESPONDER"); }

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

    private void decision(long assignmentId, String decision, long responderId) throws Exception {
        mockMvc.perform(post("/api/v1/assignments/" + assignmentId + "/decision")
                        .header("Authorization", bearer(accountOf(responderId), "RESPONDER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"" + decision + "\"}"))
                .andExpect(status().isOk());
    }

    private void moveTo(long assignmentId, String target, long responderId) throws Exception {
        mockMvc.perform(patch("/api/v1/assignments/" + assignmentId + "/status")
                        .header("Authorization", bearer(accountOf(responderId), "RESPONDER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + target + "\"}"))
                .andExpect(status().isOk());
    }

    // ---------- the assigned responder ----------

    @Test
    void anAssignedResponderMayReadTheIncidentButWithoutTheDispatchList() throws Exception {
        long assigned = responderWithAccount("det-assigned", "water_rescue", 21.4261);
        responderWithAccount("det-colleague", "water_rescue", 21.4262);   // still a candidate for staff
        long incident = reportDrowning();
        dispatchOk(incident, assigned);

        IncidentResponse seenByResponder = service.getForUser(incident, responder(assigned));
        assertThat(seenByResponder.id()).isEqualTo(incident);
        assertThat(seenByResponder.location()).isNotNull();              // they need the place to go there
        assertThat(seenByResponder.recommendedResponders()).isEmpty();   // ... not their colleagues' details

        IncidentResponse seenByStaff = service.getForUser(incident, new CurrentUser(userId("admin1"), "ADMIN"));
        assertThat(seenByStaff.recommendedResponders()).hasSize(1);
        assertThat(seenByStaff.recommendedResponders().get(0).name()).isEqualTo("det-colleague");
    }

    @Test
    void aPendingAssignmentIsEnoughSoTheResponderCanDecideKnowingTheLocation() throws Exception {
        long assigned = responderWithAccount("det-pending", "water_rescue", 21.4261);
        long incident = reportDrowning();
        dispatchOk(incident, assigned);

        assertThat(service.getForUser(incident, responder(assigned)).id()).isEqualTo(incident);
    }

    @Test
    void aResponderKeepsAccessToTheIncidentsTheyCompleted() throws Exception {
        long assigned = responderWithAccount("det-done", "water_rescue", 21.4261);
        long incident = reportDrowning();
        long assignment = dispatchOk(incident, assigned);
        decision(assignment, "ACCEPT", assigned);
        moveTo(assignment, "EN_ROUTE", assigned);
        moveTo(assignment, "ON_SCENE", assigned);
        moveTo(assignment, "COMPLETED", assigned);

        IncidentResponse seen = service.getForUser(incident, responder(assigned));
        assertThat(seen.status()).isEqualTo(IncidentStatus.RESOLVED);
    }

    // ---------- everyone else ----------

    @Test
    void aResponderWhoWasNeverAssignedIsRefused() throws Exception {
        long assigned = responderWithAccount("det-in", "water_rescue", 21.4261);
        long outsider = responderWithAccount("det-out", "water_rescue", 21.4262);   // eligible, but not dispatched
        long incident = reportDrowning();
        dispatchOk(incident, assigned);

        assertThatThrownBy(() -> service.getForUser(incident, responder(outsider)))
                .isInstanceOf(IncidentAccessDeniedException.class);
    }

    @Test
    void beingAssignedToOneIncidentDoesNotOpenAnother() throws Exception {
        long assigned = responderWithAccount("det-one", "water_rescue", 21.4261);
        long incidentA = reportDrowning();
        long incidentB = reportDrowning();
        dispatchOk(incidentA, assigned);

        assertThat(service.getForUser(incidentA, responder(assigned)).id()).isEqualTo(incidentA);
        assertThatThrownBy(() -> service.getForUser(incidentB, responder(assigned)))
                .isInstanceOf(IncidentAccessDeniedException.class);
    }

    @Test
    void aResponderWhoDeclinedLosesAccess() throws Exception {
        long decliner = responderWithAccount("det-decline", "water_rescue", 21.4261);
        long incident = reportDrowning();
        long assignment = dispatchOk(incident, decliner);
        assertThat(service.getForUser(incident, responder(decliner)).id()).isEqualTo(incident);

        decision(assignment, "DECLINE", decliner);

        assertThatThrownBy(() -> service.getForUser(incident, responder(decliner)))
                .isInstanceOf(IncidentAccessDeniedException.class);
    }

    @Test
    void aResponderWhoseAssignmentWasCancelledLosesAccess() throws Exception {
        long cancelled = responderWithAccount("det-cancel", "water_rescue", 21.4261);
        long incident = reportDrowning();
        long assignment = dispatchOk(incident, cancelled);
        assertThat(service.getForUser(incident, responder(cancelled)).id()).isEqualTo(incident);

        mockMvc.perform(post("/api/v1/assignments/" + assignment + "/cancel")
                        .header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Reassigned\"}"))
                .andExpect(status().isOk());

        assertThatThrownBy(() -> service.getForUser(incident, responder(cancelled)))
                .isInstanceOf(IncidentAccessDeniedException.class);
    }

    // ---------- the rules that existed before still hold ----------

    @Test
    void theReporterAndStaffStillReadTheirIncidents() throws Exception {
        long incident = reportDrowning();

        assertThat(service.getForUser(incident, new CurrentUser(userId("tourist1"), "TOURIST")).id())
                .isEqualTo(incident);
        assertThat(service.getForUser(incident, new CurrentUser(userId("admin1"), "ADMIN")).id())
                .isEqualTo(incident);
        assertThat(service.getForUser(incident, new CurrentUser(account("det-coord", "COORDINATOR"), "COORDINATOR")).id())
                .isEqualTo(incident);
    }

    @Test
    void anotherTouristIsStillRefused() throws Exception {
        long incident = reportDrowning();
        CurrentUser stranger = new CurrentUser(account("det-other-tourist", "TOURIST"), "TOURIST");

        assertThatThrownBy(() -> service.getForUser(incident, stranger))
                .isInstanceOf(IncidentAccessDeniedException.class);
    }

    @Test
    void aMissingIncidentIsA404EvenForSomeoneWhoWouldBeRefused() throws Exception {
        long outsider = responderWithAccount("det-missing", "water_rescue", 21.4261);

        assertThatThrownBy(() -> service.getForUser(999_999, responder(outsider)))
                .isInstanceOf(IncidentNotFoundException.class);
    }
}