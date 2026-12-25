package com.artonad.incident;

import com.artonad.support.AbstractApiTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 2, Dev 1, Phase 6: the incident JSON carries resolvedAt (the OpenAPI marks it "pending Dev1
 * confirmation"). It is null while the incident is open and an ISO-8601 UTC timestamp, in the same format
 * as createdAt, once the responder completes the assignment.
 */
class IncidentResolvedAtApiTest extends AbstractApiTest {

    private static final String DROWNING = """
            {"type":"DROWNING","peopleCount":2,"location":{"lat":21.4260,"lng":91.9710}}""";

    private String admin()   { return bearer(userId("admin1"), "ADMIN"); }
    private String tourist() { return bearer(userId("tourist1"), "TOURIST"); }

    @Test
    void resolvedAtIsNullWhileOpenAndFilledOnceTheResponderCompletes() throws Exception {
        long responder = responderWithAccount("res-lg", "water_rescue", 21.4261);
        long responderAccount = jdbc.sql("SELECT user_id FROM responders WHERE id = :id")
                .param("id", responder).query(Long.class).single();
        String responderToken = bearer(responderAccount, "RESPONDER");

        // 1. a new incident: the create response, the detail and the list all say resolvedAt = null
        String created = mockMvc.perform(post("/api/v1/incidents")
                        .header("Authorization", tourist()).contentType(MediaType.APPLICATION_JSON).content(DROWNING))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resolvedAt").value(nullValue()))
                .andReturn().getResponse().getContentAsString();
        long incident = ((Number) JsonPath.read(created, "$.id")).longValue();
        mockMvc.perform(get("/api/v1/incidents/" + incident).header("Authorization", tourist()))
                .andExpect(jsonPath("$.resolvedAt").value(nullValue()));
        mockMvc.perform(get("/api/v1/incidents").header("Authorization", admin()))
                .andExpect(jsonPath("$[0].resolvedAt").value(nullValue()));

        // 2. dispatch and walk the assignment to the end
        String dispatched = mockMvc.perform(post("/api/v1/incidents/" + incident + "/assignments")
                        .header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responderId\": " + responder + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long assignment = ((Number) JsonPath.read(dispatched, "$.id")).longValue();
        mockMvc.perform(post("/api/v1/assignments/" + assignment + "/decision")
                        .header("Authorization", responderToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"ACCEPT\"}"))
                .andExpect(status().isOk());
        for (String step : new String[]{"EN_ROUTE", "ON_SCENE"}) {
            mockMvc.perform(patch("/api/v1/assignments/" + assignment + "/status")
                            .header("Authorization", responderToken).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"" + step + "\"}"))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/incidents/" + incident).header("Authorization", admin()))
                    .andExpect(jsonPath("$.resolvedAt").value(nullValue()));   // still open
        }
        mockMvc.perform(patch("/api/v1/assignments/" + assignment + "/status")
                        .header("Authorization", responderToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isOk());

        // 3. resolved: status RESOLVED and a timestamp, in the detail (reporter and staff) and in the list
        String detail = mockMvc.perform(get("/api/v1/incidents/" + incident).header("Authorization", tourist()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedAt").isString())
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/api/v1/incidents/" + incident).header("Authorization", admin()))
                .andExpect(jsonPath("$.resolvedAt").isString());
        mockMvc.perform(get("/api/v1/incidents").header("Authorization", admin()))
                .andExpect(jsonPath("$[0].status").value("RESOLVED"))
                .andExpect(jsonPath("$[0].resolvedAt").isString());

        // The value is the one stored in the database, and it is not before the incident was created.
        Boolean sameInstant = jdbc.sql("""
                SELECT date_trunc('second', resolved_at) = date_trunc('second', CAST(:resolved AS timestamptz))
                       AND resolved_at >= created_at
                FROM incidents WHERE id = :id
                """).param("resolved", (String) JsonPath.read(detail, "$.resolvedAt")).param("id", incident)
                .query(Boolean.class).single();
        assertThat(sameInstant).isTrue();
    }
}