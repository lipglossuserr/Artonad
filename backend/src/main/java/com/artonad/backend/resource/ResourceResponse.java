
package com.artonad.backend.resource;

public record ResourceResponse(
        Long id,
        Long ownerUserId,
        String name,
        String type,
        Integer totalQuantity,
        Integer availableQuantity,
        String verificationStatus,
        LocationResponse location
) {
    public record LocationResponse(
            Double lat,
            Double lng
    ) {}
}
