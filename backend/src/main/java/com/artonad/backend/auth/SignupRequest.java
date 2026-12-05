package com.artonad.backend.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SignupRequest(
    @NotBlank @Size(max = 100) String name,
    @Size(max = 30) String phone,
    @NotBlank @Email @Size(max = 255) String email,
    @NotBlank @Size(max = 100) String username,
    @NotBlank @Size(min = 8, max = 72) String password
) {}
