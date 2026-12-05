package com.artonad.backend.auth;

import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminUserController(
            AppUserRepository userRepository,
            PasswordEncoder passwordEncoder) {

        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @PostMapping
    public ResponseEntity<AdminCreateUserResponse> createUser(
            @Valid @RequestBody AdminCreateUserRequest request) {

        // Allow only professional roles
        if (!"RESPONDER".equals(request.role())
                && !"COORDINATOR".equals(request.role())) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid role");
        }

        // Check for duplicate username
        if (userRepository.existsByUsername(request.username())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Username already exists");
        }

        // Check for duplicate email
        if (userRepository.existsByEmail(request.email())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Email already exists");
        }

        // Check BCrypt password byte limit
        if (request.password()
                .getBytes(StandardCharsets.UTF_8).length > 72) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Password must not exceed 72 bytes");
        }

        // Hash password
        String hashedPassword =
                passwordEncoder.encode(request.password());

        // Create user account
        AppUser user = new AppUser(
                request.name(),
                request.phone(),
                request.email(),
                request.username(),
                hashedPassword,
                request.role()
        );

        // Save to database
        AppUser savedUser;

        try {
            savedUser = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Account conflicts with existing data");
        }

        // Return safe response
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(new AdminCreateUserResponse(
                        savedUser.getUserId(),
                        savedUser.getName(),
                        savedUser.getRole()
                ));
    }
}