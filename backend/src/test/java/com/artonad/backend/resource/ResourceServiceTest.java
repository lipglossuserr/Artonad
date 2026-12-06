package com.artonad.backend.resource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResourceServiceTest {

    private ResourceRepository resourceRepository;
    private ResourceVerificationRepository verificationRepository;
    private ResourceService resourceService;

    @BeforeEach
    void setUp() {
        resourceRepository = mock(ResourceRepository.class);
        verificationRepository = mock(ResourceVerificationRepository.class);

        resourceService = new ResourceService(
                resourceRepository, verificationRepository);
    }

    @Test
    void shouldAllowOwnerToUpdateAvailability() {
        Resource resource = ResourceTestFixtures.createResource(1L, 10L, 5, 5);

        when(resourceRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(resource));
        when(resourceRepository.save(resource)).thenReturn(resource);
        when(verificationRepository
                .findFirstByResourceIdOrderByVerifiedAtDescVerificationIdDesc(1L))
                .thenReturn(Optional.empty());

        ResourceResponse response =
                resourceService.updateAvailability(1L, 10L, 3);

        assertEquals(3, response.availableQuantity());
        verify(resourceRepository).save(resource);
    }

    @Test
    void shouldRejectAnotherUsersAvailabilityUpdate() {
        Resource resource = ResourceTestFixtures.createResource(1L, 10L, 5, 5);

        when(resourceRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(resource));

        assertThrows(ResponseStatusException.class,
                () -> resourceService.updateAvailability(1L, 20L, 3));

        verify(resourceRepository, never()).save(any());
    }

    @Test
    void shouldRejectAvailabilityGreaterThanCapacity() {
        Resource resource = ResourceTestFixtures.createResource(1L, 10L, 5, 5);

        when(resourceRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(resource));

        ResourceValidationException exception = assertThrows(
                ResourceValidationException.class,
                () -> resourceService.updateAvailability(1L, 10L, 6));

        assertEquals(
                "Available quantity cannot exceed total quantity",
                exception.getMessage());

        verify(resourceRepository, never()).save(any());
    }

    @Test
    void shouldRejectNegativeAvailability() {
        Resource resource = ResourceTestFixtures.createResource(1L, 10L, 5, 5);

        when(resourceRepository.findByIdForUpdate(1L))
                .thenReturn(Optional.of(resource));

        assertThrows(ResourceValidationException.class,
                () -> resourceService.updateAvailability(1L, 10L, -1));

        verify(resourceRepository, never()).save(any());
    }

    @Test
    void shouldReturnNotFoundWhenResourceDoesNotExist() {
        when(resourceRepository.findByIdForUpdate(99L))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> resourceService.updateAvailability(99L, 10L, 2));

        assertEquals(404, exception.getStatusCode().value());
    }

    @Test
    void shouldRejectInvalidResourceTypeFilter() {
        assertThrows(ResourceValidationException.class,
                () -> resourceService.getAllResources("INVALID_TYPE", null));

        verify(resourceRepository, never()).findAll();
    }

    @Test
    void shouldRejectInvalidVerificationStatusFilter() {
        assertThrows(ResourceValidationException.class,
                () -> resourceService.getAllResources(null, "INVALID_STATUS"));

        verify(resourceRepository, never()).findAll();
    }

    @Test
    void shouldAllowAdminToVerifyResource() {
        Resource resource = ResourceTestFixtures.createResource(1L, 10L, 5, 5);

        ResourceVerificationRequest request = new ResourceVerificationRequest();
        request.setStatus("VERIFIED");
        request.setReason("Resource inspected and approved");

        when(resourceRepository.findById(1L))
                .thenReturn(Optional.of(resource));
        when(verificationRepository.save(any(ResourceVerification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(verificationRepository
                .findFirstByResourceIdOrderByVerifiedAtDescVerificationIdDesc(1L))
                .thenAnswer(invocation -> {
                    ResourceVerification verification = new ResourceVerification();
                    verification.setResourceId(1L);
                    verification.setVerifiedBy(99L);
                    verification.setVerificationStatus("VERIFIED");
                    return Optional.of(verification);
                });

        ResourceResponse response =
                resourceService.verifyResource(1L, 99L, request);

        assertEquals("VERIFIED", response.verificationStatus());

        verify(verificationRepository).save(argThat(verification ->
                verification.getResourceId().equals(1L)
                && verification.getVerifiedBy().equals(99L)
                && verification.getVerificationStatus().equals("VERIFIED")
                && verification.getRemarks().equals("Resource inspected and approved")
        ));
    }

    @Test
    void shouldReturnNotFoundWhenVerifyingMissingResource() {
        when(resourceRepository.findById(99L))
                .thenReturn(Optional.empty());

        ResourceVerificationRequest request = new ResourceVerificationRequest();
        request.setStatus("VERIFIED");
        request.setReason("Inspected");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> resourceService.verifyResource(99L, 99L, request));

        assertEquals(404, exception.getStatusCode().value());

        verify(verificationRepository, never()).save(any());
    }
}
