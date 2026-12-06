
package com.artonad.backend.resource;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ResourceVerificationRepository
        extends JpaRepository<ResourceVerification, Long> {

    List<ResourceVerification> findByResourceId(Long resourceId);

    Optional<ResourceVerification>
    findFirstByResourceIdOrderByVerifiedAtDescVerificationIdDesc(Long resourceId);
}
