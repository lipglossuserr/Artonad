
package com.artonad.backend.resource;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

@Service
public class ResourceService {

    private final ResourceRepository resourceRepository;
    private final ResourceVerificationRepository verificationRepository;

    private static final Set<String> RESOURCE_TYPES = Set.of(
            "LIFE_JACKET",
            "RESCUE_BOAT",
            "FIRE_EXTINGUISHER",
            "FIRST_AID_KIT",
            "OTHER"
    );

    private static final Set<String> VERIFICATION_STATUSES = Set.of(
            "PENDING",
            "VERIFIED",
            "REJECTED"
    );

    public ResourceService(
            ResourceRepository resourceRepository,
            ResourceVerificationRepository verificationRepository) {
        this.resourceRepository = resourceRepository;
        this.verificationRepository = verificationRepository;
    }

    // Register a resource for the logged-in user
    @Transactional
    public ResourceResponse createResource(Long userId, ResourceRequest request) {

        Resource resource = new Resource();

        resource.setOwnerUserId(userId);
        resource.setName(request.getName());
        resource.setType(request.getType());
        resource.setCapacity(request.getTotalQuantity());
        resource.setAvailableQuantity(request.getTotalQuantity());
        resource.setStatus("AVAILABLE");
        resource.setLatitude(request.getLocation().getLat());
        resource.setLongitude(request.getLocation().getLng());

        Resource saved = resourceRepository.save(resource);

        return toResponse(saved);
    }

    // Get resources owned by the logged-in user
    @Transactional(readOnly = true)
    public List<ResourceResponse> getMyResources(Long userId) {

        return resourceRepository.findByOwnerUserId(userId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // Get all resources, optionally filtered by type and verification status
    @Transactional(readOnly = true)
    public List<ResourceResponse> getAllResources(
            String type, String verificationStatus) {

        if (type != null && !RESOURCE_TYPES.contains(type)) {
            throw new ResourceValidationException(
                    "Invalid resource type filter");
        }

        if (verificationStatus != null
                && !VERIFICATION_STATUSES.contains(verificationStatus)) {
            throw new ResourceValidationException(
                    "Invalid verification status filter");
        }

        return resourceRepository.findAll()
                .stream()
                .filter(resource ->
                        type == null || type.equals(resource.getType()))
                .filter(resource -> verificationStatus == null
                        || verificationStatus.equals(
                                getVerificationStatus(resource.getResourceId())))
                .map(this::toResponse)
                .toList();
    }

    // Update availability with a database row lock
    @Transactional
    public ResourceResponse updateAvailability(
            Long resourceId, Long userId, Integer availableQuantity) {

        Resource resource = resourceRepository.findByIdForUpdate(resourceId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Resource not found"));

        if (!resource.getOwnerUserId().equals(userId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You can only update your own resources");
        }

        if (availableQuantity == null || availableQuantity < 0) {
            throw new ResourceValidationException(
                    "Available quantity cannot be negative or null");
        }

        if (availableQuantity > resource.getCapacity()) {
            throw new ResourceValidationException(
                    "Available quantity cannot exceed total quantity");
        }

        resource.setAvailableQuantity(availableQuantity);

        Resource saved = resourceRepository.save(resource);

        return toResponse(saved);
    }

    // Verify or reject a resource (ADMIN only through SecurityConfig)
    @Transactional
    public ResourceResponse verifyResource(
            Long resourceId,
            Long adminId,
            ResourceVerificationRequest request) {

        Resource resource = resourceRepository.findById(resourceId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Resource not found"));

        ResourceVerification verification = new ResourceVerification();

        verification.setResourceId(resourceId);
        verification.setVerifiedBy(adminId);
        verification.setVerificationStatus(request.getStatus());
        verification.setRemarks(request.getReason());

        verificationRepository.save(verification);

        return toResponse(resource);
    }

    // Find the latest verification status. No record means PENDING.
    private String getVerificationStatus(Long resourceId) {

        return verificationRepository
                .findFirstByResourceIdOrderByVerifiedAtDescVerificationIdDesc(
                        resourceId)
                .map(ResourceVerification::getVerificationStatus)
                .orElse("PENDING");
    }

    // Convert database entity into API response
    private ResourceResponse toResponse(Resource resource) {

        return new ResourceResponse(
                resource.getResourceId(),
                resource.getOwnerUserId(),
                resource.getName(),
                resource.getType(),
                resource.getCapacity(),
                resource.getAvailableQuantity(),
                getVerificationStatus(resource.getResourceId()),
                new ResourceResponse.LocationResponse(
                        resource.getLatitude(),
                        resource.getLongitude())
        );
    }
}
