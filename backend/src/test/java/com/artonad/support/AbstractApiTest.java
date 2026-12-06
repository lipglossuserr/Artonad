package com.artonad.support;

import com.artonad.TestcontainersConfiguration;
import com.artonad.backend.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/** Real PostGIS container, real security filter chain, real JWTs. Wipes domain tables before every test. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class AbstractApiTest {

    @Autowired protected JdbcClient jdbc;
    @Autowired protected MockMvc mockMvc;
    @Autowired protected JwtService jwtService;

    @BeforeEach
    protected void cleanDatabase() {
        // CASCADE also empties assignment, incident_log, domain_event and responder_capability.
        jdbc.sql("TRUNCATE incidents, responders, resorts, risk_zones RESTART IDENTITY CASCADE").update();
    }

    protected String bearer(long userId, String role) {
        return "Bearer " + jwtService.generateToken(userId, role);
    }

    protected long userId(String username) {
        return jdbc.sql("SELECT user_id FROM app_user WHERE username = :u")
                .param("u", username).query(Long.class).single();
    }

    /** Idempotent: creates the account if missing. Accounts survive between tests; responder links do not. */
    protected long account(String username, String role) {
        return jdbc.sql("""
                        INSERT INTO app_user (name, username, password_hash, role)
                        VALUES (:u, :u, 'not-a-real-hash', :r)
                        ON CONFLICT (username) DO UPDATE SET role = EXCLUDED.role
                        RETURNING user_id
                        """)
                .param("u", username).param("r", role).query(Long.class).single();
    }
    /** Linked RESPONDER account + responder row + one capability. Returns the responder id. */
    protected long responderWithAccount(String name, String capabilityCode, double lat) {
        long userId = account("acct-" + name, "RESPONDER");
        String role = "water_rescue".equals(capabilityCode) ? "LIFEGUARD" : "FIREFIGHTER";
        long id = jdbc.sql("""
                        INSERT INTO responders (name, role, available, lat, lng, user_id)
                        VALUES (:n, :r, TRUE, :lat, 91.971, :u) RETURNING id
                        """)
                .param("n", name).param("r", role).param("lat", lat).param("u", userId)
                .query(Long.class).single();
        jdbc.sql("INSERT INTO responder_capability (responder_id, capability_code) VALUES (:id, :c)")
                .param("id", id).param("c", capabilityCode).update();
        return id;
    }
}