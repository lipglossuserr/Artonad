package com.artonad.backend.escalation;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class EscalationService {

    private final EscalationRepository repository;

    public EscalationService(
            EscalationRepository repository) {

        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<Long> findCandidates() {

        return repository.findOverdueCandidates();
    }

    @Transactional
    public boolean processAssignment(Long assignmentId) {

        var reference =
            repository.findAssignment(assignmentId);

        if (reference.isEmpty()) {
            return false;
        }

        var assignment = reference.get();

        // Shared lock order:
        // incident -> responder -> assignment

        var incidentStatus =
            repository.lockIncident(
                assignment.incidentId()
            );

        if (incidentStatus.isEmpty()) {
            return false;
        }

        if (!repository.lockResponder(
                assignment.responderId())) {

            return false;
        }

        // Recheck assignment after acquiring locks.

        if (!repository.claimOverdue(
                assignmentId, assignment)) {

            return false;
        }

        repository.insertEscalation(assignmentId);

        repository.insertAudit(
            assignment.incidentId(),
            assignmentId,
            incidentStatus.get()
        );

        repository.insertDomainEvent(
            assignment.incidentId(),
            assignmentId
        );

        return true;
    }
}