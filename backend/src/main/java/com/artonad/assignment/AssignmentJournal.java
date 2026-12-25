package com.artonad.assignment;

import com.artonad.assignment.AssignmentRepository.IncidentLock;
import com.artonad.audit.AuditWriter;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * One place that decides what an assignment change writes to the audit log and to the outbox, so
 * every operation (accept, decline, progress, cancel, reassign) uses the same keys.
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

    /**
     * Audit row (the staff timeline): the incident went from one status to another.
     * extra is optional key/value pairs for the details, for example "reason", "...".
     */
    public void log(String action, long actorUserId, IncidentLock incident, AssignmentRow assignment,
                    String assignmentStatus, String incidentFrom, String incidentTo, Object... extra) {
        Map<String, Object> details = AuditWriter.fields(
                "fromStatus", incidentFrom,
                "toStatus", incidentTo,
                "assignmentId", assignment.id(),
                "responderId", assignment.responderId(),
                "assignmentStatus", assignmentStatus);
        for (int i = 0; i < extra.length; i += 2) {
            details.put((String) extra[i], extra[i + 1]);
        }
        audit.log(incident.id(), actorUserId, action, details);
    }

    /** Outbox event. No locations, no victim details and no free text, ever. */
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
                       String assignmentStatus, String incidentFrom, String incidentTo, Object... extra) {
        log(type, actorUserId, incident, assignment, assignmentStatus, incidentFrom, incidentTo, extra);
        event(type, actorUserId, incident, assignment, assignmentStatus, incidentTo);
    }
}