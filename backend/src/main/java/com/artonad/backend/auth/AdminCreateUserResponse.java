package com.artonad.backend.auth;

public record AdminCreateUserResponse(
        Long userId,
        String name,
        String role
) {}