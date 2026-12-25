package com.artonad.incident;

import com.artonad.assignment.AssignmentSql;
import com.artonad.incident.dto.IncidentResponse.ResponderRef;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Every PostGIS query lives here, so it is easy to review and explain. */
@Repository
public class SpatialRepository {

    public record ResortHit(long id, int distanceM) {}

    private record RecommendationRow(long incidentId, String incidentType, BigDecimal radiusKm,
                                     long id, String name, String role, int distanceM,
                                     List<String> capabilityCodes) {}

    /** Contract: return the top 3 nearest eligible responders. */
    static final int MAX_RECOMMENDATIONS = 3;

    /**
     * Eligibility, per incident: linked RESPONDER account, the capability this incident type needs
     * (with a valid or open-ended certification), on duty, inside the response rule's radius, and
     * not on an active assignment. Nearest first, ties broken by id. RESOLVED incidents get none.
     */
    /**
     * The eligibility rules, written ONCE: the FROM/WHERE part shared by the recommendation list
     * and the dispatch recheck. Expects the aliases i (incident) and rule (its response rule).
     */
    private static final String ELIGIBLE_RESPONDERS = """
            responders r
            JOIN app_user u
              ON u.user_id = r.user_id AND u.role = 'RESPONDER'
            JOIN responder_capability c
              ON c.responder_id = r.id
             AND c.capability_code = CASE i.type WHEN 'DROWNING' THEN 'water_rescue'
                                                 WHEN 'FIRE'     THEN 'firefighting' END
             AND (c.valid_until IS NULL OR c.valid_until >= CURRENT_DATE)
            WHERE r.available = TRUE
              AND ST_DWithin(r.location, i.location, (rule.search_radius_km * 1000)::double precision)
              AND NOT EXISTS (SELECT 1 FROM assignment a
                              WHERE a.responder_id = r.id AND a.status IN %s)
            """.formatted(AssignmentSql.ACTIVE);

    /** The response rule of an incident: its own rule_id, or the active rule of its type for old rows. */
    private static final String RULE_OF_INCIDENT = """
            response_rule rule
              ON rule.rule_id = COALESCE(i.rule_id,
                   (SELECT x.rule_id FROM response_rule x WHERE x.incident_type = i.type AND x.is_active))
            """;

    private static final String RECOMMENDATION_SQL = """
            SELECT i.id AS incident_id, i.type AS incident_type, rule.search_radius_km,
                   cand.id, cand.name, cand.role,
                   ROUND(cand.dist)::int AS distance_m, cand.codes
            FROM incidents i
            JOIN %s
            CROSS JOIN LATERAL (
                SELECT r.id, r.name, r.role,
                       ST_Distance(r.location, i.location) AS dist,
                       (SELECT array_agg(c2.capability_code ORDER BY c2.capability_code)
                          FROM responder_capability c2 WHERE c2.responder_id = r.id) AS codes
                FROM %s
                ORDER BY dist, r.id
                LIMIT :limit
            ) cand
            WHERE i.id IN (:ids)
              AND i.status <> 'RESOLVED'
            ORDER BY i.id, cand.dist, cand.id
            """.formatted(RULE_OF_INCIDENT, ELIGIBLE_RESPONDERS);

    private final JdbcClient jdbc;

    public SpatialRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Zone tagging. ST_MakePoint takes (lng, lat). SRID 4326 = WGS84 (GPS coordinates).
     * If zones overlap, the highest risk level wins; ties go to the lowest id (deterministic).
     */
    public Optional<Long> findZoneIdAt(double lat, double lng) {
        return jdbc.sql("""
                        SELECT id
                        FROM risk_zones
                        WHERE ST_Contains(boundary, ST_SetSRID(ST_MakePoint(:lng, :lat), 4326))
                        ORDER BY CASE risk_level WHEN 'HIGH' THEN 3 WHEN 'MEDIUM' THEN 2 ELSE 1 END DESC,
                                 id
                        LIMIT 1
                        """)
                .param("lat", lat)
                .param("lng", lng)
                .query(Long.class)
                .optional();
    }

    /**
     * Nearest resort within maxMeters. Casting the point to geography makes ST_Distance and
     * ST_DWithin work in METERS.
     */
    public Optional<ResortHit> findNearestResort(double lat, double lng, double maxMeters) {
        return jdbc.sql("""
                        SELECT r.id,
                               ROUND(ST_Distance(r.location, pt.g))::int AS distance_m
                        FROM resorts r
                        CROSS JOIN (SELECT ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography AS g) pt
                        WHERE ST_DWithin(r.location, pt.g, :maxMeters)
                        ORDER BY ST_Distance(r.location, pt.g)
                        LIMIT 1
                        """)
                .param("lat", lat)
                .param("lng", lng)
                .param("maxMeters", maxMeters)
                .query((rs, rowNum) -> new ResortHit(rs.getLong("id"), rs.getInt("distance_m")))
                .optional();
    }

    /**
     * Recommendations for one or many incidents in a single query. The LATERAL subquery runs once
     * per incident and sees that incident's type, location and rule. Incidents with nobody eligible
     * simply have no entry in the returned map.
     */
    public Map<Long, List<ResponderRef>> recommendResponders(Collection<Long> incidentIds) {
        if (incidentIds.isEmpty()) {
            return Map.of();
        }
        List<RecommendationRow> rows = jdbc.sql(RECOMMENDATION_SQL)
                .param("limit", MAX_RECOMMENDATIONS)
                .param("ids", incidentIds)
                .query(this::mapRecommendation)
                .list();

        // Rows arrive ordered by incident, then distance, so the list position is the rank.
        Map<Long, List<ResponderRef>> result = new LinkedHashMap<>();
        for (RecommendationRow row : rows) {
            List<ResponderRef> list = result.computeIfAbsent(row.incidentId(), k -> new ArrayList<>());
            String reason = RecommendationReason.of(row.incidentType(), list.size() + 1, row.radiusKm());
            list.add(new ResponderRef(row.id(), row.name(), row.role(), row.distanceM(),
                    row.capabilityCodes(), reason));
        }
        return result;
    }
    /** Dispatch recheck: the same rules as the recommendation list, for one named responder. */
    public boolean isEligible(long incidentId, long responderId) {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM incidents i
                            JOIN %s
                            CROSS JOIN LATERAL (
                                SELECT r.id FROM %s AND r.id = :responderId
                            ) cand
                            WHERE i.id = :incidentId
                        )
                        """.formatted(RULE_OF_INCIDENT, ELIGIBLE_RESPONDERS))
                .param("incidentId", incidentId)
                .param("responderId", responderId)
                .query(Boolean.class)
                .single();
    }

    private RecommendationRow mapRecommendation(ResultSet rs, int rowNum) throws SQLException {
        String[] codes = (String[]) rs.getArray("codes").getArray();
        return new RecommendationRow(
                rs.getLong("incident_id"),
                rs.getString("incident_type"),
                rs.getBigDecimal("search_radius_km"),
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("role"),
                rs.getInt("distance_m"),
                List.of(codes));
    }
}