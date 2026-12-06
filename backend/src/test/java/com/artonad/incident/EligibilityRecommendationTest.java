package com.artonad.incident;

import com.artonad.incident.dto.IncidentResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Sprint 2 eligibility rules, on a real PostGIS database. Responders sit north of the sample point. */
class EligibilityRecommendationTest extends AbstractPostgisTest {

    @Test
    void aResponderWithoutALinkedAccountIsNeverRecommended() {
        long unlinked = rawResponder("Unlinked", "LIFEGUARD", true, north(1), null);
        capability(unlinked, "water_rescue", null);
        insertResponder("Linked", "LIFEGUARD", true, north(2));

        assertThat(names(report(IncidentType.DROWNING))).containsExactly("Linked");
    }

    @Test
    void anAccountThatIsNotAResponderAccountDoesNotCount() {
        long tourist = account("elig-tourist", "TOURIST");
        long id = rawResponder("Wrong Account", "LIFEGUARD", true, north(1), tourist);
        capability(id, "water_rescue", null);

        assertThat(report(IncidentType.DROWNING).recommendedResponders()).isEmpty();
    }

    @Test
    void aResponderWithoutTheRequiredCapabilityIsSkipped() {
        long user = account("elig-nocap", "RESPONDER");
        long id = rawResponder("No Capability", "LIFEGUARD", true, north(1), user);
        capability(id, "first_aid", null);      // trained, but not for water rescue

        assertThat(report(IncidentType.DROWNING).recommendedResponders()).isEmpty();
    }

    @Test
    void anExpiredCertificationIsSkippedButAValidOrOpenEndedOneCounts() {
        long expired = rawResponder("Expired", "LIFEGUARD", true, north(1), account("elig-expired", "RESPONDER"));
        capability(expired, "water_rescue", LocalDate.now().minusDays(3));
        long valid = rawResponder("Valid", "LIFEGUARD", true, north(2), account("elig-valid", "RESPONDER"));
        capability(valid, "water_rescue", LocalDate.now().plusDays(3));
        long open = rawResponder("Open", "LIFEGUARD", true, north(3), account("elig-open", "RESPONDER"));
        capability(open, "water_rescue", null);

        assertThat(names(report(IncidentType.DROWNING))).containsExactly("Valid", "Open");
    }

    @Test
    void respondersBeyondTheRuleRadiusAreSkipped() {
        insertResponder("Inside", "LIFEGUARD", true, north(40));     // about 4.4 km
        insertResponder("Outside", "LIFEGUARD", true, north(50));    // about 5.5 km

        assertThat(names(report(IncidentType.DROWNING))).containsExactly("Inside");
    }

    @Test
    void theRadiusComesFromTheResponseRuleAtReadTime() {
        insertResponder("Mid", "LIFEGUARD", true, north(15));        // about 1.7 km
        IncidentResponse incident = report(IncidentType.DROWNING);
        assertThat(names(incident)).containsExactly("Mid");

        setDrowningRadiusKm("1");
        try {
            assertThat(service.getById(incident.id()).recommendedResponders()).isEmpty();
        } finally {
            setDrowningRadiusKm("5");
        }
    }

    @Test
    void aResponderOnAnActiveAssignmentIsSkippedButAFinishedOneIsNot() {
        long busy = insertResponder("Busy", "LIFEGUARD", true, north(1));
        long freed = insertResponder("Freed", "LIFEGUARD", true, north(2));
        insertResponder("Free", "LIFEGUARD", true, north(3));
        long staff = account("elig-staff", "COORDINATOR");
        IncidentResponse earlier = report(IncidentType.DROWNING);
        assignment(earlier.id(), busy, staff, "ACCEPTED");
        assignment(earlier.id(), freed, staff, "DECLINED");

        assertThat(names(report(IncidentType.DROWNING))).containsExactly("Freed", "Free");
    }

    @Test
    void equalDistancesAreBrokenByTheLowestId() {
        insertResponder("Twin A", "LIFEGUARD", true, north(2));
        insertResponder("Twin B", "LIFEGUARD", true, north(2));

        assertThat(names(report(IncidentType.DROWNING))).containsExactly("Twin A", "Twin B");
    }

    @Test
    void eachRecommendationExplainsItselfAndListsItsCapabilities() {
        insertResponder("Near", "LIFEGUARD", true, north(1));
        insertResponder("Next", "LIFEGUARD", true, north(2));

        var recommended = report(IncidentType.DROWNING).recommendedResponders();

        assertThat(recommended.get(0).reason())
                .isEqualTo("Available; water rescue trained; nearest eligible responder");
        assertThat(recommended.get(1).reason())
                .isEqualTo("Available; water rescue trained; within 5 km of the incident");
        assertThat(recommended.get(0).capabilityCodes()).containsExactly("water_rescue");
    }

    @Test
    void aResolvedIncidentGetsNoRecommendations() {
        insertResponder("Near", "LIFEGUARD", true, north(1));
        IncidentResponse incident = report(IncidentType.DROWNING);
        jdbc.sql("UPDATE incidents SET status = 'RESOLVED', resolved_at = now() WHERE id = :id")
                .param("id", incident.id()).update();

        assertThat(service.getById(incident.id()).recommendedResponders()).isEmpty();
    }

    // ---------- helpers ----------

    private long account(String username, String role) {
        return jdbc.sql("""
                        INSERT INTO app_user (name, username, password_hash, role)
                        VALUES (:u, :u, 'not-a-real-hash', :r)
                        ON CONFLICT (username) DO UPDATE SET role = EXCLUDED.role
                        RETURNING user_id
                        """)
                .param("u", username).param("r", role).query(Long.class).single();
    }

    private long rawResponder(String name, String role, boolean available, double lat, Long userId) {
        return jdbc.sql("""
                        INSERT INTO responders (name, role, available, lat, lng, user_id)
                        VALUES (:n, :r, :a, :lat, :lng, :u) RETURNING id
                        """)
                .param("n", name).param("r", role).param("a", available)
                .param("lat", lat).param("lng", LNG)
                .param("u", userId, Types.BIGINT)
                .query(Long.class).single();
    }

    private void capability(long responderId, String code, LocalDate validUntil) {
        jdbc.sql("INSERT INTO responder_capability (responder_id, capability_code, valid_until) VALUES (:r, :c, :v)")
                .param("r", responderId).param("c", code)
                .param("v", validUntil == null ? null : java.sql.Date.valueOf(validUntil), Types.DATE)
                .update();
    }

    private void assignment(long incidentId, long responderId, long staff, String status) {
        jdbc.sql("""
                        INSERT INTO assignment (incident_id, responder_id, assigned_by, status, ack_deadline_at)
                        VALUES (:i, :r, :u, :s, now() + interval '5 minutes')
                        """)
                .param("i", incidentId).param("r", responderId).param("u", staff).param("s", status).update();
    }

    private void setDrowningRadiusKm(String km) {
        jdbc.sql("UPDATE response_rule SET search_radius_km = :km WHERE incident_type = 'DROWNING' AND is_active")
                .param("km", new BigDecimal(km)).update();
    }
}