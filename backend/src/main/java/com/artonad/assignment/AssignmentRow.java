package com.artonad.assignment;

import com.artonad.assignment.dto.AssignmentView;

import java.time.Instant;

/** One assignment as stored. responderUserId is for ownership checks and never leaves the server. */
public record AssignmentRow(
        long id,
        long incidentId,
        long responderId,
        Long responderUserId,
        String status,
        Instant assignedAt,
        Instant ackDeadlineAt,
        Instant acknowledgedAt,
        Instant completedAt,
        Instant overdueAt) {

    /** Overdue is only a flag on a PENDING assignment, never a state of its own. */
    public boolean overdue() {
        return "PENDING".equals(status) && overdueAt != null;
    }

    public AssignmentView toView() {
        return new AssignmentView(id, incidentId, responderId, status,
                assignedAt, ackDeadlineAt, acknowledgedAt, completedAt, overdue());
    }
}