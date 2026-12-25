package com.artonad.incident;

import java.math.BigDecimal;

/** Plain-language reason shown next to each recommendation. Built only from facts, no scores. */
final class RecommendationReason {

    private RecommendationReason() {}

    static String of(String incidentType, int rank, BigDecimal radiusKm) {
        String skill = "DROWNING".equals(incidentType) ? "water rescue trained" : "firefighting trained";
        if (rank == 1) {
            return "Available; " + skill + "; nearest eligible responder";
        }
        return "Available; " + skill + "; within " + radiusKm.stripTrailingZeros().toPlainString()
                + " km of the incident";
    }
}