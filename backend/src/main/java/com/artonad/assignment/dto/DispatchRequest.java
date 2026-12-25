package com.artonad.assignment.dto;

import jakarta.validation.constraints.NotNull;

public record DispatchRequest(
        @NotNull(message = "responderId is required")
        Long responderId) {
}