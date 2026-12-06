
-- Dev6: Read-only reporting views
-- Migration: V9
-- Purpose: Provide reporting data without modifying operational records.

-- ============================================================
-- 1. INCIDENT SUMMARY VIEW
-- ============================================================
-- One row per incident.
-- No assignment join is used, preventing duplicate incident counts.

CREATE OR REPLACE VIEW v_incident_summary AS
SELECT
    id AS incident_id,
    type AS incident_type,
    severity,
    status,
    created_at,
    resolved_at
FROM incidents;


-- ============================================================
-- 2. RESPONDER WORKLOAD VIEW
-- ============================================================
-- One row per responder-assignment.
-- LEFT JOIN preserves responders who have no assignment history.
-- acknowledged_at supports average acknowledgment calculations.
-- active_count represents the responder's current active assignments.

CREATE OR REPLACE VIEW v_responder_workload AS
SELECT
    r.id AS responder_id,
    r.name AS responder_name,
    a.assignment_id,
    a.status AS assignment_status,
    a.assigned_at,
    a.acknowledged_at,
    a.completed_at,

    COUNT(a.assignment_id) FILTER (
        WHERE a.status IN (
            'PENDING',
            'ACCEPTED',
            'EN_ROUTE',
            'ON_SCENE'
        )
    ) OVER (
        PARTITION BY r.id
    ) AS active_count

FROM responders r
LEFT JOIN assignment a
    ON a.responder_id = r.id;
