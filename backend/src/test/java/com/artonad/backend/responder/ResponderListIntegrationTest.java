package com.artonad.backend.responder;

import com.artonad.support.AbstractApiTest;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ResponderListIntegrationTest extends AbstractApiTest {

    @Test
    void staffCanReadExtendedResponderList() throws Exception {

        long owner = account("dev2-list-responder", "RESPONDER");
        long staff = account("dev2-list-coordinator", "COORDINATOR");

        long responder = jdbc.sql("""
                INSERT INTO responders
                    (name, role, available, lat, lng,
                     user_id, location_updated_at)
                VALUES
                    ('Demo Lifeguard', 'LIFEGUARD', TRUE,
                     21.43, 92.01, :owner, now())
                RETURNING id
                """)
                .param("owner", owner)
                .query(Long.class).single();

        jdbc.sql("""
                INSERT INTO responder_capability
                    (responder_id, capability_code)
                VALUES (:id, 'water_rescue')
                """)
                .param("id", responder).update();

        mockMvc.perform(get("/api/v1/responders")
                .header("Authorization", bearer(staff, "COORDINATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(responder))
                .andExpect(jsonPath("$[0].name").value("Demo Lifeguard"))
                .andExpect(jsonPath("$[0].role").value("LIFEGUARD"))
                .andExpect(jsonPath("$[0].available").value(true))
                .andExpect(jsonPath("$[0].location.lat").value(21.43))
                .andExpect(jsonPath("$[0].location.lng").value(92.01))
                .andExpect(jsonPath("$[0].userId").value(owner))
                .andExpect(jsonPath("$[0].capabilityCodes[0]").value("water_rescue"))
                .andExpect(jsonPath("$[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$[0].locationUpdatedAt").isString());

        long incident = jdbc.sql("""
                INSERT INTO incidents
                    (type, severity, people_count, lat, lng)
                VALUES ('DROWNING', 'HIGH', 1, 21.43, 92.01)
                RETURNING id
                """).query(Long.class).single();

        jdbc.sql("""
                INSERT INTO assignment
                    (incident_id, responder_id, assigned_by,
                     status, ack_deadline_at)
                VALUES (:i, :r, :u, 'PENDING',
                        now() + interval '5 minutes')
                """)
                .param("i", incident)
                .param("r", responder)
                .param("u", staff).update();

        mockMvc.perform(get("/api/v1/responders")
                .header("Authorization", bearer(staff, "COORDINATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].available").value(false))
                .andExpect(jsonPath("$[0].status").value("BUSY"));

        mockMvc.perform(get("/api/v1/responders")
                .header("Authorization", bearer(owner, "RESPONDER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/responders"))
                .andExpect(status().isUnauthorized());
    }
}
