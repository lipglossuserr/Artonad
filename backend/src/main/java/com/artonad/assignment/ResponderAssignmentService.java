package com.artonad.assignment;

import com.artonad.assignment.AssignmentRepository.IncidentLock;
import com.artonad.assignment.dto.AssignmentView;
import com.artonad.assignment.dto.DecisionRequest.Decision;
import com.artonad.assignment.dto.ProgressRequest.Progress;
import com.artonad.common.CurrentUser;
import com.artonad.common.DomainException;
import com.artonad.incident.IncidentStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * The responder's side of an assignment: own list, accept/decline, and the progress buttons.
 *
 * Every write runs in one transaction that holds the locks in the system-wide order
 * (incident, then responder, then the assignment row), changes the assignment AND the incident, and
 * writes the audit row and the outbox event. Any failure rolls the whole thing back.
 */
@Service
public class ResponderAssignmentService {

    private static final String STALE =
            "The incident is no longer in the state this action expects. Refresh and try again.";

    /** Both rows, read AFTER their locks were taken. */
    private record Locked(IncidentLock incident, AssignmentRow assignment) {}

    private final AssignmentRepository repository;
    private final AssignmentJournal journal;

    public ResponderAssignmentService(AssignmentRepository repository, AssignmentJournal journal) {
        this.repository = repository;
        this.journal = journal;
    }

    // ---------- GET /assignments/me ----------

    @Transactional(readOnly = true)
    public List<AssignmentView> mine(CurrentUser caller) {
        caller.requireResponder();
        long responderId = repository.responderIdOfUser(caller.userId())
                .orElseThrow(() -> DomainException.notFound("No responder profile is linked to this account"));
        return repository.findByResponder(responderId).stream().map(AssignmentRow::toView).toList();
    }

    // ---------- POST /assignments/{id}/decision ----------

    @Transactional
    public AssignmentView decide(long assignmentId, Decision decision, CurrentUser caller) {
        Locked locked = lockOwned(assignmentId, caller);
        AssignmentRow row = locked.assignment();
        IncidentLock incident = locked.incident();

        // A late acceptance is valid: overdue is only a flag on a PENDING assignment, so PENDING is enough.
        if (!AssignmentStatus.PENDING.name().equals(row.status())) {
            throw DomainException.conflict(
                    "This assignment is " + row.status() + " and can no longer be accepted or declined");
        }
        requireIncident(incident, IncidentStatus.ASSIGNED);

        if (decision == Decision.ACCEPT) {
            requireOneRow(repository.recordDecision(assignmentId, AssignmentStatus.ACCEPTED.name()));
            repository.setIncidentStatus(incident.id(), IncidentStatus.ACCEPTED.name());
            journal.record("ASSIGNMENT_ACCEPTED", caller.userId(), incident, row,
                    AssignmentStatus.ACCEPTED.name(), IncidentStatus.ASSIGNED.name(), IncidentStatus.ACCEPTED.name());
        } else {
            requireOneRow(repository.recordDecision(assignmentId, AssignmentStatus.DECLINED.name()));
            // The incident goes back to REPORTED only when no active assignment remains.
            String incidentAfter = IncidentStatus.ASSIGNED.name();
            if (!repository.hasAnyActiveAssignment(incident.id())) {
                repository.setIncidentStatus(incident.id(), IncidentStatus.REPORTED.name());
                incidentAfter = IncidentStatus.REPORTED.name();
            }
            journal.record("ASSIGNMENT_DECLINED", caller.userId(), incident, row,
                    AssignmentStatus.DECLINED.name(), IncidentStatus.ASSIGNED.name(), incidentAfter);
        }
        return reload(assignmentId);
    }

    // ---------- PATCH /assignments/{id}/status ----------

    @Transactional
    public AssignmentView updateProgress(long assignmentId, Progress target, CurrentUser caller) {
        Locked locked = lockOwned(assignmentId, caller);
        AssignmentRow row = locked.assignment();
        IncidentLock incident = locked.incident();

        AssignmentStatus current = AssignmentStatus.valueOf(row.status());
        AssignmentStatus next = AssignmentStatus.valueOf(target.name());
        if (!current.canMoveTo(next)) {
            throw DomainException.conflict(current == AssignmentStatus.PENDING
                    ? "Accept the assignment before reporting progress"
                    : "An assignment that is " + current + " cannot move to " + next);
        }

        switch (target) {
            case EN_ROUTE -> advance(row, incident, caller, AssignmentStatus.ACCEPTED, AssignmentStatus.EN_ROUTE,
                    IncidentStatus.ACCEPTED, IncidentStatus.EN_ROUTE);
            case ON_SCENE -> advance(row, incident, caller, AssignmentStatus.EN_ROUTE, AssignmentStatus.ON_SCENE,
                    IncidentStatus.EN_ROUTE, IncidentStatus.ON_SCENE);
            case COMPLETED -> finish(row, incident, caller);
        }
        return reload(assignmentId);
    }

    /** EN_ROUTE and ON_SCENE: one assignment step, the matching incident step, one audit row, one event. */
    private void advance(AssignmentRow row, IncidentLock incident, CurrentUser caller,
                         AssignmentStatus from, AssignmentStatus to,
                         IncidentStatus incidentFrom, IncidentStatus incidentTo) {
        requireIncident(incident, incidentFrom);
        requireOneRow(repository.moveStatus(row.id(), from.name(), to.name()));
        repository.setIncidentStatus(incident.id(), incidentTo.name());
        journal.record("ASSIGNMENT_PROGRESS_UPDATED", caller.userId(), incident, row,
                to.name(), incidentFrom.name(), incidentTo.name());
    }

    /**
     * COMPLETED resolves the incident in the same transaction (and stamps resolved_at). One audit row
     * (the incident is now RESOLVED) but two events: staff hear about the progress, the reporter about the resolution.
     */
    private void finish(AssignmentRow row, IncidentLock incident, CurrentUser caller) {
        requireIncident(incident, IncidentStatus.ON_SCENE);
        requireOneRow(repository.complete(row.id()));
        repository.resolveIncident(incident.id());

        String done = AssignmentStatus.COMPLETED.name();
        String from = IncidentStatus.ON_SCENE.name();
        String to = IncidentStatus.RESOLVED.name();
        journal.log("INCIDENT_RESOLVED", caller.userId(), incident, row, done, from, to);
        journal.event("ASSIGNMENT_PROGRESS_UPDATED", caller.userId(), incident, row, done, to);
        journal.event("INCIDENT_RESOLVED", caller.userId(), incident, row, done, to);
    }

    // ---------- helpers ----------

    /**
     * Role gate, then 404 for a missing id (never 403), then 403 for someone else's assignment, then the
     * locks in the system-wide order. The incident and responder of an assignment never change, so reading
     * them before the locks is safe; the assignment row itself is re-read under its lock.
     */
    private Locked lockOwned(long assignmentId, CurrentUser caller) {
        caller.requireResponder();
        AssignmentRow peek = repository.findById(assignmentId)
                .orElseThrow(() -> notFound(assignmentId));
        if (!Objects.equals(peek.responderUserId(), caller.userId())) {
            throw DomainException.forbidden("You can only act on your own assignments");
        }

        IncidentLock incident = repository.lockIncident(peek.incidentId())
                .orElseThrow(() -> DomainException.notFound("Incident " + peek.incidentId() + " not found"));
        repository.lockResponder(peek.responderId());
        AssignmentRow row = repository.lockAssignment(assignmentId)
                .orElseThrow(() -> notFound(assignmentId));
        return new Locked(incident, row);
    }

    /** A delayed action may never overwrite a newer incident state. */
    private static void requireIncident(IncidentLock incident, IncidentStatus expected) {
        if (!expected.name().equals(incident.status())) {
            throw DomainException.conflict(STALE);
        }
    }

    private static void requireOneRow(int changed) {
        if (changed != 1) {
            throw DomainException.conflict("The assignment changed while you were working on it. Refresh and try again.");
        }
    }

    private AssignmentView reload(long assignmentId) {
        return repository.findById(assignmentId).orElseThrow(() -> notFound(assignmentId)).toView();
    }

    private static DomainException notFound(long assignmentId) {
        return DomainException.notFound("Assignment " + assignmentId + " not found");
    }
}