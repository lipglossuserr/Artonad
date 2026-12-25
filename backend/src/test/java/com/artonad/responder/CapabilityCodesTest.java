package com.artonad.responder;

import com.artonad.common.DomainException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CapabilityCodesTest {

    @Test
    void waterRescueMakesALifeguardEvenWithExtraCapabilities() {
        var codes = CapabilityCodes.validated(List.of("water_rescue", "first_aid"));
        assertThat(CapabilityCodes.primaryRoleFor(codes)).isEqualTo("LIFEGUARD");
    }

    @Test
    void firefightingMakesAFirefighter() {
        var codes = CapabilityCodes.validated(List.of("firefighting", "boat_operation"));
        assertThat(CapabilityCodes.primaryRoleFor(codes)).isEqualTo("FIREFIGHTER");
    }

    @Test
    void bothPrimaryCapabilitiesAreRejected() {
        var codes = CapabilityCodes.validated(List.of("water_rescue", "firefighting"));
        assertThatThrownBy(() -> CapabilityCodes.primaryRoleFor(codes))
                .isInstanceOf(DomainException.class).hasMessageContaining("exactly one");
    }

    @Test
    void noPrimaryCapabilityIsRejected() {
        var codes = CapabilityCodes.validated(List.of("first_aid"));
        assertThatThrownBy(() -> CapabilityCodes.primaryRoleFor(codes))
                .isInstanceOf(DomainException.class).hasMessageContaining("exactly one");
    }

    @Test
    void anUnknownCodeIsRejected() {
        assertThatThrownBy(() -> CapabilityCodes.validated(List.of("flying")))
                .isInstanceOf(DomainException.class).hasMessageContaining("flying");
    }
}