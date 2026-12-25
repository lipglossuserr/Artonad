package com.artonad.assignment.dto;

import jakarta.validation.constraints.NotNull;

/**
 * PATCH /assignments/{id}/status body: {"status": "EN_ROUTE" | "ON_SCENE" | "COMPLETED"}.
 * Any other value (PENDING, ACCEPTED, CANCELLED, ...) is rejected as a 400 before the service runs.
 */
public record ProgressRequest(
        @NotNull(message = "status is required")
        Progress status) {

    public enum Progress { EN_ROUTE, ON_SCENE, COMPLETED }
}