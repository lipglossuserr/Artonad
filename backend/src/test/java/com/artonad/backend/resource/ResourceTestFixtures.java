package com.artonad.backend.resource;

import org.springframework.test.util.ReflectionTestUtils;

public class ResourceTestFixtures {

    public static Resource createResource(
            Long resourceId, Long ownerId, int capacity, int availableQuantity) {

        Resource resource = new Resource();

        ReflectionTestUtils.setField(resource, "resourceId", resourceId);

        resource.setOwnerUserId(ownerId);
        resource.setName("Test Rescue Boat");
        resource.setType("RESCUE_BOAT");
        resource.setCapacity(capacity);
        resource.setAvailableQuantity(availableQuantity);
        resource.setStatus("AVAILABLE");
        resource.setLatitude(21.42);
        resource.setLongitude(91.97);

        return resource;
    }
}
