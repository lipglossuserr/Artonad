package com.artonad.backend.notification;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.AssertTrue;

public record NotificationReadRequest(
        @NotNull
        @AssertTrue
        Boolean read
) {}