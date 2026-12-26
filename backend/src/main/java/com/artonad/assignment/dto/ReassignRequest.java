package com.artonad.assignment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** POST /assignments/{id}/reassign body: {"responderId": 12, "reason": "Closer lifeguard is free"}. */
public record ReassignRequest(
        @NotNull(message = "responderId is required")
        Long responderId,

        @NotBlank(message = "reason is required")
        @Size(max = 500, message = "reason must be at most 500 characters")
        String reason) {
}