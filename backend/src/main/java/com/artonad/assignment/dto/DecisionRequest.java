package com.artonad.assignment.dto;

import jakarta.validation.constraints.NotNull;

/** POST /assignments/{id}/decision body: {"decision": "ACCEPT"} or {"decision": "DECLINE"}. */
public record DecisionRequest(
        @NotNull(message = "decision is required")
        Decision decision) {

    public enum Decision { ACCEPT, DECLINE }
}