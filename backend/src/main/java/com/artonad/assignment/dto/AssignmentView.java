package com.artonad.assignment.dto;

import java.time.Instant;

public record AssignmentView(
        long id,
        long incidentId,
        long responderId,
        String status,
        Instant assignedAt,
        Instant ackDeadlineAt,
        Instant acknowledgedAt,
        Instant completedAt,
        boolean overdue) {
}