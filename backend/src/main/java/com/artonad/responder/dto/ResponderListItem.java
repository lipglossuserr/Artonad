package com.artonad.responder.dto;

import com.artonad.incident.dto.LocationDto;

import java.time.Instant;
import java.util.List;

/** Legacy GET /responders keys (id, name, role, available, location) plus the appended ones. */
public record ResponderListItem(
        Long id,
        String name,
        String role,
        boolean available,
        LocationDto location,
        Long userId,
        List<String> capabilityCodes,
        String status,
        Instant locationUpdatedAt) {
}