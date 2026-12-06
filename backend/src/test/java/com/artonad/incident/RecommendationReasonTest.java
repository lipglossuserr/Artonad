package com.artonad.incident;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class RecommendationReasonTest {

    @Test
    void theNearestResponderIsLabelledAsSuch() {
        assertThat(RecommendationReason.of("DROWNING", 1, new BigDecimal("5.000")))
                .isEqualTo("Available; water rescue trained; nearest eligible responder");
    }

    @Test
    void laterRespondersNameTheRadiusWithoutTrailingZeros() {
        assertThat(RecommendationReason.of("FIRE", 2, new BigDecimal("5.000")))
                .isEqualTo("Available; firefighting trained; within 5 km of the incident");
        assertThat(RecommendationReason.of("FIRE", 3, new BigDecimal("2.500")))
                .isEqualTo("Available; firefighting trained; within 2.5 km of the incident");
    }
}