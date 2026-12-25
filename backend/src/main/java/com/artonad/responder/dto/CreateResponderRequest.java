package com.artonad.responder.dto;

import com.artonad.incident.dto.LocationDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateResponderRequest(
        @NotNull(message = "userId is required")
        Long userId,

        @Size(max = 100, message = "teamName must be at most 100 characters")
        String teamName,

        @NotEmpty(message = "capabilityCodes must not be empty")
        List<String> capabilityCodes,

        @NotNull(message = "location is required")
        @Valid
        LocationDto location) {
}