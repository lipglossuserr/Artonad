package com.artonad.incident;

import com.artonad.support.AbstractApiTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IncidentRecommendationsApiTest extends AbstractApiTest {

    private static final String DROWNING = """
            {"type":"DROWNING","peopleCount":2,"location":{"lat":21.4260,"lng":91.9710}}""";

    private String tourist() { return bearer(userId("tourist1"), "TOURIST"); }
    private String admin()   { return bearer(userId("admin1"), "ADMIN"); }

    private long reportDrowning() throws Exception {
        String json = mockMvc.perform(post("/api/v1/incidents")
                        .header("Authorization", tourist())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(DROWNING))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    @Test
    void staffGetEligibleRespondersWithReasonsAndCapabilities() throws Exception {
        responderWithAccount("api-near", "water_rescue", 21.4261);
        long id = reportDrowning();

        mockMvc.perform(get("/api/v1/incidents/" + id + "/recommendations").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("api-near"))
                .andExpect(jsonPath("$[0].role").value("LIFEGUARD"))
                .andExpect(jsonPath("$[0].distanceM").isNumber())
                .andExpect(jsonPath("$[0].capabilityCodes[0]").value("water_rescue"))
                .andExpect(jsonPath("$[0].reason").value(startsWith("Available; water rescue trained")));
    }

    @Test
    void theIncidentDetailCarriesTheSameRecommendations() throws Exception {
        responderWithAccount("api-same", "water_rescue", 21.4261);
        long id = reportDrowning();

        mockMvc.perform(get("/api/v1/incidents/" + id).header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendedResponders[0].name").value("api-same"))
                .andExpect(jsonPath("$.recommendedResponders[0].reason").isString());
    }

    @Test
    void nobodyEligibleGivesAnEmptyArrayNotAnError() throws Exception {
        long id = reportDrowning();

        mockMvc.perform(get("/api/v1/incidents/" + id + "/recommendations").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void onlyStaffMayAskForRecommendations() throws Exception {
        long id = reportDrowning();
        String path = "/api/v1/incidents/" + id + "/recommendations";

        mockMvc.perform(get(path).header("Authorization", tourist()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("FORBIDDEN"));
        mockMvc.perform(get(path).header("Authorization", bearer(account("api-resp", "RESPONDER"), "RESPONDER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(path).header("Authorization", bearer(account("api-coord", "COORDINATOR"), "COORDINATOR")))
                .andExpect(status().isOk());
        mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/incidents/999999/recommendations").header("Authorization", admin()))
                .andExpect(status().isNotFound());
    }
}