package com.artonad.assignment;

public final class AssignmentSql {

    private AssignmentSql() {}

    /** Statuses that hold a responder and an incident. Keep identical to the partial unique indexes in V6. */
    public static final String ACTIVE = "('PENDING', 'ACCEPTED', 'EN_ROUTE', 'ON_SCENE')";
}