package com.artonad.assignment;

import com.artonad.assignment.AssignmentRepository.IncidentLock;
import com.artonad.assignment.AssignmentRepository.ResponderLock;
import com.artonad.assignment.dto.AssignmentView;
import com.artonad.audit.AuditWriter;
import com.artonad.common.CurrentUser;
import com.artonad.common.DomainException;
import com.artonad.incident.IncidentStatus;
import com.artonad.incident.SpatialRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
public class AssignmentService {

    private final AssignmentRepository repository;
    private final SpatialRepository spatial;
    private final AuditWriter audit;

    public AssignmentService(AssignmentRepository repository, SpatialRepository spatial, AuditWriter audit) {
        this.repository = repository;
        this.spatial = spatial;
        this.audit = audit;
    }

    /** Staff dispatch one responder to one incident. Everything below commits together or not at all. */
    @Transactional
    public AssignmentView dispatch(long incidentId, long responderId, CurrentUser caller) {
        caller.requireStaff();

        // Lock order, everywhere in the system: incident, then responder, then the assignment row.
        IncidentLock incident = repository.lockIncident(incidentId)
                .orElseThrow(() -> DomainException.notFound("Incident " + incidentId + " not found"));
        if (IncidentStatus.RESOLVED.name().equals(incident.status())) {
            throw DomainException.conflict("This incident is already resolved");
        }
        if (repository.hasActiveAssignmentForIncident(incidentId)) {
            throw DomainException.conflict("This incident already has an active assignment");
        }

        ResponderLock responder = repository.lockResponder(responderId)
                .orElseThrow(() -> DomainException.invalid("responderId does not match a responder"));

        // Recheck now that both rows are locked: eligibility may have changed since the list was shown.
        if (!spatial.isEligible(incidentId, responderId)) {
            throw DomainException.conflict(
                    "This responder is not eligible for the incident right now. Refresh the recommendations and choose again.");
        }
        int timeoutMinutes = repository.ackTimeoutMinutes(incidentId)
                .orElseThrow(() -> DomainException.conflict("No active response rule exists for this incident type"));

        long assignmentId;
        try {
            assignmentId = repository.insert(incidentId, responderId, caller.userId(), timeoutMinutes);
        } catch (DataIntegrityViolationException e) {
            // The partial unique indexes: the last line of defence if the checks above were ever bypassed.
            throw DomainException.conflict("This responder or incident already has an active assignment");
        }
        repository.setIncidentStatus(incidentId, IncidentStatus.ASSIGNED.name());

        audit.log(incidentId, caller.userId(), "ASSIGNMENT_CREATED", AuditWriter.fields(
                "fromStatus", incident.status(),
                "toStatus", IncidentStatus.ASSIGNED.name(),
                "assignmentId", assignmentId,
                "responderId", responderId));
        audit.event("ASSIGNMENT_CREATED", incidentId, assignmentId, caller.userId(), AuditWriter.fields(
                "assignmentStatus", "PENDING",
                "incidentStatus", IncidentStatus.ASSIGNED.name(),
                "assigneeUserId", responder.userId(),
                "reporterUserId", incident.reporterId()));

        return load(assignmentId).toView();
    }

    @Transactional(readOnly = true)
    public List<AssignmentView> historyFor(long incidentId, CurrentUser caller) {
        caller.requireStaff();
        if (!repository.incidentExists(incidentId)) {
            throw DomainException.notFound("Incident " + incidentId + " not found");
        }
        return repository.findByIncident(incidentId).stream().map(AssignmentRow::toView).toList();
    }

    @Transactional(readOnly = true)
    public AssignmentView getForUser(long assignmentId, CurrentUser caller) {
        AssignmentRow row = load(assignmentId);                 // a missing id is always 404, never 403
        boolean owner = caller.isResponder() && Objects.equals(row.responderUserId(), caller.userId());
        if (!caller.isStaff() && !owner) {
            throw DomainException.forbidden("You can only view your own assignments");
        }
        return row.toView();
    }

    private AssignmentRow load(long assignmentId) {
        return repository.findById(assignmentId)
                .orElseThrow(() -> DomainException.notFound("Assignment " + assignmentId + " not found"));
    }
}