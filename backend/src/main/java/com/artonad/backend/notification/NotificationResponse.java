package com.artonad.backend.notification;

import java.time.Instant;

public record NotificationResponse(
        Long id,
        String type,
        Long incidentId,
        Long assignmentId,
        String message,
        boolean read,
        Instant createdAt
) {}