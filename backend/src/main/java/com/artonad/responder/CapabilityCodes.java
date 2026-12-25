package com.artonad.responder;

import com.artonad.common.DomainException;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Supported capability codes and the role they imply in Sprint 2. */
public final class CapabilityCodes {

    private CapabilityCodes() {}

    public static final String WATER_RESCUE = "water_rescue";
    public static final String FIREFIGHTING = "firefighting";

    private static final Set<String> SUPPORTED =
            Set.of(WATER_RESCUE, FIREFIGHTING, "first_aid", "boat_operation", "other");

    public static Set<String> validated(List<String> requested) {
        Set<String> codes = new LinkedHashSet<>();
        for (String code : requested) {
            if (code == null || !SUPPORTED.contains(code)) {
                throw DomainException.invalid("capabilityCodes must come from " + new TreeSet<>(SUPPORTED)
                        + ", but got: " + code);
            }
            codes.add(code);
        }
        return codes;
    }

    /** Sprint 2 profiles carry exactly one primary capability; it decides the legacy role. */
    public static String primaryRoleFor(Set<String> codes) {
        boolean water = codes.contains(WATER_RESCUE);
        boolean fire = codes.contains(FIREFIGHTING);
        if (water == fire) {
            throw DomainException.invalid(
                    "Choose exactly one primary capability: water_rescue (lifeguard) or firefighting (firefighter)");
        }
        return water ? "LIFEGUARD" : "FIREFIGHTER";
    }
}