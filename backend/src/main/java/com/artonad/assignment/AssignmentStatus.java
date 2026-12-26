package com.artonad.assignment;

import java.util.EnumSet;
import java.util.Set;

/**
 * The assignment state machine of the contract, in one place.
 *
 * <pre>
 *   PENDING --> ACCEPTED --> EN_ROUTE --> ON_SCENE --> COMPLETED
 *      |            |           |            |
 *      +--> DECLINED|           |            |         (DECLINED, CANCELLED, COMPLETED are terminal)
 *      +--> CANCELLED  <--------+------------+   staff may cancel any active assignment
 * </pre>
 *
 * "Overdue" is NOT a state: it is a flag on a PENDING assignment (see AssignmentRow.overdue()).
 * The active statuses must stay identical to AssignmentSql.ACTIVE and to the partial unique indexes in V6;
 * AssignmentStatusTest fails if they ever drift apart.
 */
public enum AssignmentStatus {
    PENDING, ACCEPTED, DECLINED, CANCELLED, EN_ROUTE, ON_SCENE, COMPLETED;

    private static final Set<AssignmentStatus> TERMINAL = EnumSet.of(DECLINED, CANCELLED, COMPLETED);

    /** True while the assignment reserves its responder and its incident. */
    public boolean isActive() {
        return !TERMINAL.contains(this);
    }

    public boolean isTerminal() {
        return TERMINAL.contains(this);
    }

    public boolean canMoveTo(AssignmentStatus target) {
        return switch (this) {
            case PENDING  -> target == ACCEPTED || target == DECLINED || target == CANCELLED;
            case ACCEPTED -> target == EN_ROUTE || target == CANCELLED;
            case EN_ROUTE -> target == ON_SCENE || target == CANCELLED;
            case ON_SCENE -> target == COMPLETED || target == CANCELLED;
            case DECLINED, CANCELLED, COMPLETED -> false;
        };
    }
}