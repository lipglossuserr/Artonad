package com.artonad.backend.timeline;

import java.time.Instant;

public record AuditEventResponse(
        Long id,
        Long incidentId,
        Long actorUserId,
        String action,
        String fromStatus,
        String toStatus,
        Instant createdAt
) {}