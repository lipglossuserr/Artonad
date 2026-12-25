package com.artonad.assignment;

import com.artonad.assignment.AssignmentRepository.IncidentLock;
import com.artonad.assignment.dto.AssignmentView;
import com.artonad.common.CurrentUser;
import com.artonad.common.DomainException;
import com.artonad.incident.IncidentStatus;
import com.artonad.incident.SpatialRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What staff do to an assignment that is already running: cancel it, or hand it to someone else.
 *
 * Both run in ONE transaction with the system-wide lock order (incident, then responders by ascending id,
 * then the assignment row). Assignment, incident, audit rows and outbox events commit together or not at all.
 * An active responder is never removed silently: a nonblank reason is mandatory and goes to the audit log.
 *
 * Resolving an incident is not a staff action in Sprint 2 (RESOLVED is terminal and is reached when the
 * responder completes the assignment, see ResponderAssignmentService).
 */
@Service
public class StaffAssignmentService {

    private static final String CANCELLED = AssignmentStatus.CANCELLED.name();

    private final AssignmentRepository repository;
    private final SpatialRepository spatial;
    private final AssignmentJournal journal;

    public StaffAssignmentService(AssignmentRepository repository, SpatialRepository spatial,
                                  AssignmentJournal journal) {
        this.repository = repository;
        this.spatial = spatial;
        this.journal = journal;
    }

    // ---------- POST /assignments/{id}/cancel ----------

    @Transactional
    public AssignmentView cancel(long assignmentId, String reason, CurrentUser caller) {
        caller.requireStaff();
        String cleanReason = cleanReason(reason);
        AssignmentRow peek = load(assignmentId);               // a missing id is a 404

        IncidentLock incident = lockIncident(peek.incidentId());
        repository.lockResponder(peek.responderId());
        AssignmentRow row = repository.lockAssignment(assignmentId)
                .orElseThrow(() -> notFound(assignmentId));    // fresh state, read under the lock
        requireActive(row, "cancelled");

        requireOneRow(repository.cancel(row.id(), cleanReason));
        String incidentAfter = releaseIncident(incident);

        journal.record("ASSIGNMENT_CANCELLED", caller.userId(), incident, row, CANCELLED,
                incident.status(), incidentAfter, "reason", cleanReason);
        return load(assignmentId).toView();
    }

    // ---------- POST /assignments/{id}/reassign ----------

    /**
     * Cancels the active assignment and creates a new PENDING one for another responder, atomically.
     * If the new responder is not eligible the whole thing rolls back and the old assignment stays active:
     * the incident is never left without its responder because a replacement did not work out.
     */
    @Transactional
    public AssignmentView reassign(long assignmentId, long newResponderId, String reason, CurrentUser caller) {
        caller.requireStaff();
        String cleanReason = cleanReason(reason);
        AssignmentRow peek = load(assignmentId);

        IncidentLock incident = lockIncident(peek.incidentId());
        lockRespondersAscending(peek.responderId(), newResponderId);
        AssignmentRow row = repository.lockAssignment(assignmentId)
                .orElseThrow(() -> notFound(assignmentId));
        requireActive(row, "reassigned");
        if (IncidentStatus.RESOLVED.name().equals(incident.status())) {
            throw DomainException.conflict("This incident is already resolved");
        }
        if (row.responderId() == newResponderId) {
            throw DomainException.conflict("That responder already holds this assignment. Choose a different responder.");
        }

        // 1. release the old responder (this write is rolled back if anything below fails)
        requireOneRow(repository.cancel(row.id(), cleanReason));
        if (repository.hasActiveAssignmentForIncident(incident.id())) {
            throw DomainException.conflict("This incident already has another active lead assignment");
        }

        // 2. recheck the new responder now that every lock is held, then create the replacement
        if (!spatial.isEligible(incident.id(), newResponderId)) {
            throw DomainException.conflict(
                    "This responder is not eligible for the incident right now. Refresh the recommendations and choose again.");
        }
        int timeoutMinutes = repository.ackTimeoutMinutes(incident.id())
                .orElseThrow(() -> DomainException.conflict("No active response rule exists for this incident type"));
        long newId;
        try {
            newId = repository.insert(incident.id(), newResponderId, caller.userId(), timeoutMinutes);
        } catch (DataIntegrityViolationException e) {
            // The partial unique indexes: the last line of defence if the checks above were ever bypassed.
            throw DomainException.conflict("This responder or incident already has an active assignment");
        }
        repository.setIncidentStatus(incident.id(), IncidentStatus.ASSIGNED.name());   // "Reassign sets ASSIGNED"

        // 3. audit and outbox: the cancellation first, then the creation, so the assignee of each is alerted
        AssignmentRow created = load(newId);
        String before = incident.status();
        journal.record("ASSIGNMENT_CANCELLED", caller.userId(), incident, row, CANCELLED,
                before, before, "reason", cleanReason, "replacedByAssignmentId", newId);
        journal.record("ASSIGNMENT_CREATED", caller.userId(), incident, created, AssignmentStatus.PENDING.name(),
                before, IncidentStatus.ASSIGNED.name(), "replacesAssignmentId", row.id());
        return created.toView();
    }

    // ---------- helpers ----------

    /**
     * After a cancellation: if the incident is not resolved and no active assignment remains, it goes back to
     * REPORTED so staff can dispatch again. Otherwise it keeps its status. Returns the status it now has.
     */
    private String releaseIncident(IncidentLock incident) {
        if (IncidentStatus.RESOLVED.name().equals(incident.status())
                || repository.hasAnyActiveAssignment(incident.id())) {
            return incident.status();
        }
        repository.setIncidentStatus(incident.id(), IncidentStatus.REPORTED.name());
        return IncidentStatus.REPORTED.name();
    }

    private IncidentLock lockIncident(long incidentId) {
        return repository.lockIncident(incidentId)
                .orElseThrow(() -> DomainException.notFound("Incident " + incidentId + " not found"));
    }

    /** Responders are always locked by ascending id, so two reassignments can never wait on each other. */
    private void lockRespondersAscending(long oldResponderId, long newResponderId) {
        for (long id : new long[]{Math.min(oldResponderId, newResponderId), Math.max(oldResponderId, newResponderId)}) {
            boolean found = repository.lockResponder(id).isPresent();
            if (!found && id == newResponderId) {
                throw DomainException.invalid("responderId does not match a responder");
            }
        }
    }

    private static void requireActive(AssignmentRow row, String verb) {
        if (!AssignmentStatus.valueOf(row.status()).isActive()) {
            throw DomainException.conflict("This assignment is " + row.status() + " and can no longer be " + verb);
        }
    }

    private static void requireOneRow(int changed) {
        if (changed != 1) {
            throw DomainException.conflict("The assignment changed while you were working on it. Refresh and try again.");
        }
    }

    private static String cleanReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw DomainException.invalid("reason is required");
        }
        return reason.trim();
    }

    private AssignmentRow load(long assignmentId) {
        return repository.findById(assignmentId).orElseThrow(() -> notFound(assignmentId));
    }

    private static DomainException notFound(long assignmentId) {
        return DomainException.notFound("Assignment " + assignmentId + " not found");
    }
}