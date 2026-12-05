package com.artonad.backend.notification;

public record DomainEvent(
        Long eventId,
        String type,
        Long incidentId,
        Long assignmentId,
        String payload
) {}
