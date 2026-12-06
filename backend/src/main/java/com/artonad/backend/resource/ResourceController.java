
package com.artonad.backend.resource;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/resources")
public class ResourceController {

    private final ResourceService resourceService;

    public ResourceController(ResourceService resourceService) {
        this.resourceService = resourceService;
    }

    // Register a resource
    @PostMapping
    public ResponseEntity<ResourceResponse> createResource(
            @Valid @RequestBody ResourceRequest request,
            Authentication authentication) {

        Long userId = getUserId(authentication);

        ResourceResponse response =
                resourceService.createResource(userId, request);

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    // Get resources belonging to the logged-in user
    @GetMapping("/me")
    public List<ResourceResponse> getMyResources(
            Authentication authentication) {

        Long userId = getUserId(authentication);

        return resourceService.getMyResources(userId);
    }

    // Staff-only resource listing with optional filters
    @GetMapping
    public List<ResourceResponse> getAllResources(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String verificationStatus,
            Authentication authentication) {

        boolean isStaff = authentication.getAuthorities().stream()
                .anyMatch(authority ->
                        Set.of("ROLE_ADMIN", "ROLE_COORDINATOR")
                                .contains(authority.getAuthority()));

        if (!isStaff) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only staff members can view all resources");
        }

        return resourceService.getAllResources(type, verificationStatus);
    }

    // Update availability
    @PatchMapping("/{id}/availability")
    public ResourceResponse updateAvailability(
            @PathVariable Long id,
            @Valid @RequestBody ResourceAvailabilityRequest request,
            Authentication authentication) {

        Long userId = getUserId(authentication);

        return resourceService.updateAvailability(
                id,
                userId,
                request.getAvailableQuantity());
    }

    // Verify or reject a resource (ADMIN only)
    @PatchMapping("/{id}/verification")
    public ResourceResponse verifyResource(
            @PathVariable Long id,
            @Valid @RequestBody ResourceVerificationRequest request,
            Authentication authentication) {

        Long adminId = getUserId(authentication);

        return resourceService.verifyResource(id, adminId, request);
    }

    // Extract the authenticated user's ID from the JWT principal
    private Long getUserId(Authentication authentication) {

        Object principal = authentication.getPrincipal();

        if (!(principal instanceof Long)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid authenticated user");
        }

        return (Long) principal;
    }
}
