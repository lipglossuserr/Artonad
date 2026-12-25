package com.artonad.assignment;

import com.artonad.assignment.AssignmentRepository.IncidentLock;
import com.artonad.audit.AuditWriter;
import org.springframework.stereotype.Component;

/**
 * One place that decides what an assignment change writes to the audit log and to the outbox, so
 * every operation (accept, decline, progress, and Phase 6's cancel/reassign) uses the same keys.
 * Dev2's consumer depends on them: assigneeUserId and reporterUserId are read from the payload.
 *
 * Call it INSIDE the transaction of the change. It never reads or writes anything else.
 */
@Component
public class AssignmentJournal {

    private final AuditWriter audit;

    public AssignmentJournal(AuditWriter audit) {
        this.audit = audit;
    }

    /** Audit row (the staff timeline): the incident went from one status to another. */
    public void log(String action, long actorUserId, IncidentLock incident, AssignmentRow assignment,
                    String assignmentStatus, String incidentFrom, String incidentTo) {
        audit.log(incident.id(), actorUserId, action, AuditWriter.fields(
                "fromStatus", incidentFrom,
                "toStatus", incidentTo,
                "assignmentId", assignment.id(),
                "responderId", assignment.responderId(),
                "assignmentStatus", assignmentStatus));
    }

    /** Outbox event. No locations and no victim details, ever. */
    public void event(String type, long actorUserId, IncidentLock incident, AssignmentRow assignment,
                      String assignmentStatus, String incidentStatus) {
        audit.event(type, incident.id(), assignment.id(), actorUserId, AuditWriter.fields(
                "assignmentStatus", assignmentStatus,
                "incidentStatus", incidentStatus,
                "assigneeUserId", assignment.responderUserId(),
                "reporterUserId", incident.reporterId()));
    }

    /** The usual case: one audit row and one event with the same name. */
    public void record(String type, long actorUserId, IncidentLock incident, AssignmentRow assignment,
                       String assignmentStatus, String incidentFrom, String incidentTo) {
        log(type, actorUserId, incident, assignment, assignmentStatus, incidentFrom, incidentTo);
        event(type, actorUserId, incident, assignment, assignmentStatus, incidentTo);
    }
}