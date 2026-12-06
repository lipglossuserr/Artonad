package com.artonad.responder.dto;

import com.artonad.incident.dto.LocationDto;

import java.time.Instant;
import java.util.List;

public record ResponderProfile(
        long id,
        Long userId,
        String name,
        String teamName,
        List<String> capabilityCodes,
        boolean available,
        String status,
        LocationDto location,
        Instant locationUpdatedAt) {
}