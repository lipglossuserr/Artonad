package com.artonad.assignment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * POST /assignments/{id}/cancel body: {"reason": "Responder reported a flat tyre"}.
 * The reason is mandatory and may not be blank: V6 refuses a CANCELLED row without one, and an active
 * responder is never removed silently.
 */
public record CancelRequest(
        @NotBlank(message = "reason is required")
        @Size(max = 500, message = "reason must be at most 500 characters")
        String reason) {
}