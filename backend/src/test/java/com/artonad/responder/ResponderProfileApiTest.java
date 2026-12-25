package com.artonad.responder;

import com.artonad.responder.dto.ResponderListItem;
import com.artonad.support.AbstractApiTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ResponderProfileApiTest extends AbstractApiTest {

    @Autowired ResponderProfileService profileService;

    // ---------- helpers ----------

    private String admin() {
        return bearer(userId("admin1"), "ADMIN");
    }

    private static String createBody(long userId, String capabilitiesJson, double lat) {
        return """
                {"userId": %d, "teamName": "Laboni Team", "capabilityCodes": %s,
                 "location": {"lat": %s, "lng": 91.971}}""".formatted(userId, capabilitiesJson, lat);
    }

    private ResultActions postProfile(String authorization, String body) throws Exception {
        var request = post("/api/v1/responders").contentType(MediaType.APPLICATION_JSON).content(body);
        if (authorization != null) request.header("Authorization", authorization);
        return mockMvc.perform(request);
    }

    private long createProfile(long userId, String capabilitiesJson) throws Exception {
        String json = postProfile(admin(), createBody(userId, capabilitiesJson, 21.426))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private ResultActions patchAs(String authorization, String path, String body) throws Exception {
        return mockMvc.perform(patch("/api/v1/responders/me/" + path)
                .header("Authorization", authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    // ---------- create ----------

    @Test
    void adminCreatesAProfileFromAResponderAccount() throws Exception {
        long account = account("resp-create", "RESPONDER");

        postProfile(admin(), createBody(account, "[\"water_rescue\",\"first_aid\"]", 21.426))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/api/v1/responders/")))
                .andExpect(jsonPath("$.userId").value(account))
                .andExpect(jsonPath("$.name").value("resp-create"))
                .andExpect(jsonPath("$.teamName").value("Laboni Team"))
                .andExpect(jsonPath("$.capabilityCodes").value(contains("first_aid", "water_rescue")))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.location.lat").value(21.426))
                .andExpect(jsonPath("$.locationUpdatedAt").isString());

        String role = jdbc.sql("SELECT role FROM responders WHERE user_id = :u")
                .param("u", account).query(String.class).single();
        assertThat(role).isEqualTo("LIFEGUARD");
    }

    @Test
    void onlyAdminsMayCreateProfiles() throws Exception {
        long account = account("resp-guard", "RESPONDER");
        String body = createBody(account, "[\"water_rescue\"]", 21.426);

        for (String authorization : List.of(
                bearer(account("coord-guard", "COORDINATOR"), "COORDINATOR"),
                bearer(account, "RESPONDER"),
                bearer(userId("tourist1"), "TOURIST"))) {
            postProfile(authorization, body)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("FORBIDDEN"));
        }
        postProfile(null, body).andExpect(status().isUnauthorized());
    }

    @Test
    void theAccountMustExistAndMustBeAResponder() throws Exception {
        for (long badAccount : new long[]{userId("tourist1"), 999_999L}) {
            postProfile(admin(), createBody(badAccount, "[\"water_rescue\"]", 21.426))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        }
    }

    @Test
    void anAccountGetsOnlyOneProfile() throws Exception {
        long account = account("resp-twice", "RESPONDER");
        createProfile(account, "[\"water_rescue\"]");

        postProfile(admin(), createBody(account, "[\"firefighting\"]", 21.426))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));
    }

    @Test
    void capabilitiesNeedExactlyOnePrimaryAndKnownCodes() throws Exception {
        long account = account("resp-caps", "RESPONDER");

        for (String capabilities : List.of(
                "[\"first_aid\"]", "[\"water_rescue\",\"firefighting\"]", "[\"flying\"]", "[]")) {
            postProfile(admin(), createBody(account, capabilities, 21.426))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        }
    }

    @Test
    void anInvalidLocationIsRejected() throws Exception {
        long account = account("resp-badloc", "RESPONDER");

        postProfile(admin(), createBody(account, "[\"water_rescue\"]", 95))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
    }

    // ---------- read ----------

    @Test
    void aResponderReadsTheirOwnProfileThroughMe() throws Exception {
        long account = account("resp-me", "RESPONDER");
        long id = createProfile(account, "[\"firefighting\"]");

        mockMvc.perform(get("/api/v1/responders/me").header("Authorization", bearer(account, "RESPONDER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        long noProfile = account("resp-noprofile", "RESPONDER");
        mockMvc.perform(get("/api/v1/responders/me").header("Authorization", bearer(noProfile, "RESPONDER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mockMvc.perform(get("/api/v1/responders/me").header("Authorization", bearer(userId("tourist1"), "TOURIST")))
                .andExpect(status().isForbidden());
    }

    @Test
    void aProfileCanBeReadByStaffAndItsOwnerOnly() throws Exception {
        long owner = account("resp-owner", "RESPONDER");
        long other = account("resp-other", "RESPONDER");
        long id = createProfile(owner, "[\"water_rescue\"]");
        String path = "/api/v1/responders/" + id;

        for (String allowed : List.of(admin(),
                bearer(account("coord-read", "COORDINATOR"), "COORDINATOR"),
                bearer(owner, "RESPONDER"))) {
            mockMvc.perform(get(path).header("Authorization", allowed)).andExpect(status().isOk());
        }
        for (String denied : List.of(bearer(other, "RESPONDER"), bearer(userId("tourist1"), "TOURIST"))) {
            mockMvc.perform(get(path).header("Authorization", denied))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("FORBIDDEN"));
        }
        mockMvc.perform(get("/api/v1/responders/999999").header("Authorization", admin()))
                .andExpect(status().isNotFound());
    }

    // ---------- availability and location ----------

    @Test
    void aResponderCanGoOffDutyAndBack() throws Exception {
        long account = account("resp-duty", "RESPONDER");
        createProfile(account, "[\"water_rescue\"]");
        String me = bearer(account, "RESPONDER");

        patchAs(me, "availability", "{\"available\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.status").value("OFF_DUTY"));

        patchAs(me, "availability", "{\"available\": true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
    }

    @Test
    void aResponderWithAnActiveAssignmentIsBusyAndCannotChangeAvailability() throws Exception {
        long account = account("resp-busy", "RESPONDER");
        long responder = createProfile(account, "[\"water_rescue\"]");
        long staff = account("coord-busy", "COORDINATOR");
        long incident = jdbc.sql("""
                        INSERT INTO incidents (type, severity, people_count, lat, lng)
                        VALUES ('DROWNING', 'HIGH', 1, 21.426, 91.971) RETURNING id
                        """).query(Long.class).single();
        jdbc.sql("""
                        INSERT INTO assignment (incident_id, responder_id, assigned_by, status, ack_deadline_at)
                        VALUES (:i, :r, :u, 'ACCEPTED', now() + interval '5 minutes')
                        """)
                .param("i", incident).param("r", responder).param("u", staff).update();
        String me = bearer(account, "RESPONDER");

        patchAs(me, "availability", "{\"available\": false}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));

        mockMvc.perform(get("/api/v1/responders/me").header("Authorization", me))
                .andExpect(jsonPath("$.status").value("BUSY"))
                .andExpect(jsonPath("$.available").value(false));
    }

    @Test
    void aResponderUpdatesTheirOwnLocation() throws Exception {
        long account = account("resp-move", "RESPONDER");
        long id = createProfile(account, "[\"water_rescue\"]");
        String me = bearer(account, "RESPONDER");

        patchAs(me, "location", "{\"lat\": 21.4300, \"lng\": 91.9800}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location.lat").value(21.43))
                .andExpect(jsonPath("$.location.lng").value(91.98));

        // The generated geography column followed lat/lng by itself.
        Double y = jdbc.sql("SELECT ST_Y(location::geometry) FROM responders WHERE id = :id")
                .param("id", id).query(Double.class).single();
        assertThat(y).isCloseTo(21.43, within(1e-9));

        patchAs(me, "location", "{\"lat\": 95, \"lng\": 91.98}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
    }

    // ---------- the shared staff list ----------

    @Test
    void theStaffListKeepsLegacyFieldsAndAddsTheNewOnes() throws Exception {
        long account = account("resp-list", "RESPONDER");
        createProfile(account, "[\"water_rescue\"]");
        jdbc.sql("""
                        INSERT INTO responders (name, role, available, lat, lng)
                        VALUES ('Unlinked Legacy', 'FIREFIGHTER', TRUE, 21.426, 91.972)
                        """).update();

        List<ResponderListItem> items = profileService.listAll();

        assertThat(items).hasSize(2);
        ResponderListItem linked = items.get(0);
        assertThat(linked.role()).isEqualTo("LIFEGUARD");
        assertThat(linked.available()).isTrue();
        assertThat(linked.status()).isEqualTo("AVAILABLE");
        assertThat(linked.userId()).isEqualTo(account);
        assertThat(linked.capabilityCodes()).containsExactly("water_rescue");

        ResponderListItem unlinked = items.get(1);
        assertThat(unlinked.userId()).isNull();
        assertThat(unlinked.capabilityCodes()).isEmpty();
    }
}