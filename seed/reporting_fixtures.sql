
-- Dev6: Historical reporting fixtures
-- Purpose: Test analytics summary and responder workload.
-- Run ONLY against an isolated local/test database.
-- Does not truncate or delete operational records.
-- Safe to run repeatedly: fixture names and incident notes are checked.

BEGIN;

-- 1. Verify the demo accounts required by the fixtures.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM app_user
        WHERE username = 'admin1' AND role = 'ADMIN'
    ) THEN
        RAISE EXCEPTION 'Required demo ADMIN account admin1 not found';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM app_user
        WHERE username = 'tourist1' AND role = 'TOURIST'
    ) THEN
        RAISE EXCEPTION 'Required demo TOURIST account tourist1 not found';
    END IF;
END;
$$;

-- 2. Insert five reporting responders.
-- The fifth responder intentionally has no assignment history.
INSERT INTO responders (name, role, available, lat, lng)
SELECT f.name, f.role, TRUE, f.lat, f.lng
FROM (VALUES
    ('DEV6_FIXTURE_Rahim',  'LIFEGUARD', 21.4300, 91.9700),
    ('DEV6_FIXTURE_Karim',  'LIFEGUARD', 21.4310, 91.9710),
    ('DEV6_FIXTURE_Nasrin', 'FIREFIGHTER', 21.4320, 91.9720),
    ('DEV6_FIXTURE_Tariq',  'FIREFIGHTER', 21.4330, 91.9730),
    ('DEV6_FIXTURE_Mitu',   'FIREFIGHTER', 21.4340, 91.9740)
) AS f(name, role, lat, lng)
WHERE NOT EXISTS (
    SELECT 1 FROM responders r WHERE r.name = f.name
);

-- 3. Add capabilities for these responders.
INSERT INTO responder_capability (responder_id, capability_code)
SELECT r.id,
       CASE r.role
           WHEN 'LIFEGUARD' THEN 'water_rescue'
           WHEN 'FIREFIGHTER' THEN 'firefighting'
       END
FROM responders r
WHERE r.name LIKE 'DEV6_FIXTURE_%'
ON CONFLICT (responder_id, capability_code) DO NOTHING;

-- 4. Insert four historical incidents.
-- One resolved, one accepted, one declined, one assigned/pending.
INSERT INTO incidents (
    type, severity, people_count, note,
    lat, lng, status, reporter_id, created_at, rule_id, resolved_at
)
SELECT
    f.type,
    f.severity,
    1,
    f.note,
    f.lat,
    f.lng,
    f.status,
    tourist.user_id,
    f.created_at,
    rule.rule_id,
    f.resolved_at
FROM (VALUES
    (
        'FIRE', 'HIGH',
        'DEV6_FIXTURE: resolved incident',
        21.4300, 91.9700, 'RESOLVED',
        TIMESTAMPTZ '2026-11-28 09:00:00+00',
        TIMESTAMPTZ '2026-11-28 09:25:00+00'
    ),
    (
        'DROWNING', 'HIGH',
        'DEV6_FIXTURE: accepted incident',
        21.4310, 91.9710, 'ACCEPTED',
        TIMESTAMPTZ '2026-11-29 10:00:00+00',
        NULL
    ),
    (
        'FIRE', 'MEDIUM',
        'DEV6_FIXTURE: declined incident',
        21.4320, 91.9720, 'REPORTED',
        TIMESTAMPTZ '2026-11-30 11:00:00+00',
        NULL
    ),
    (
        'DROWNING', 'LOW',
        'DEV6_FIXTURE: overdue pending incident',
        21.4330, 91.9730, 'ASSIGNED',
        TIMESTAMPTZ '2026-12-01 12:00:00+00',
        NULL
    )
) AS f(type, severity, note, lat, lng, status, created_at, resolved_at)
CROSS JOIN (
    SELECT user_id FROM app_user WHERE username = 'tourist1'
) AS tourist
JOIN response_rule rule
    ON rule.incident_type = f.type
   AND rule.is_active = TRUE
WHERE NOT EXISTS (
    SELECT 1 FROM incidents i WHERE i.note = f.note
);

-- 5. Insert historical assignments.
-- Acknowledged rows include ACCEPTED, DECLINED and COMPLETED decisions.
-- The pending row has no acknowledgment and is overdue.
INSERT INTO assignment (
    incident_id, responder_id, assigned_by, assigned_role, status,
    assigned_at, ack_deadline_at, acknowledged_at,
    completed_at, overdue_at, cancellation_reason
)
SELECT
    i.id,
    r.id,
    admin.user_id,
    'LEAD',
    f.status,
    f.assigned_at,
    f.ack_deadline_at,
    f.acknowledged_at,
    f.completed_at,
    f.overdue_at,
    f.cancellation_reason
FROM (VALUES
    (
        'DEV6_FIXTURE: resolved incident',
        'DEV6_FIXTURE_Nasrin',
        'COMPLETED',
        TIMESTAMPTZ '2026-11-28 09:02:00+00',
        TIMESTAMPTZ '2026-11-28 09:07:00+00',
        TIMESTAMPTZ '2026-11-28 09:04:00+00',
        TIMESTAMPTZ '2026-11-28 09:20:00+00',
        NULL::TIMESTAMPTZ,
        NULL::TEXT
    ),
    (
        'DEV6_FIXTURE: accepted incident',
        'DEV6_FIXTURE_Rahim',
        'ACCEPTED',
        TIMESTAMPTZ '2026-11-29 10:02:00+00',
        TIMESTAMPTZ '2026-11-29 10:07:00+00',
        TIMESTAMPTZ '2026-11-29 10:05:00+00',
        NULL::TIMESTAMPTZ,
        NULL::TIMESTAMPTZ,
        NULL::TEXT
    ),
    (
        'DEV6_FIXTURE: declined incident',
        'DEV6_FIXTURE_Karim',
        'DECLINED',
        TIMESTAMPTZ '2026-11-30 11:02:00+00',
        TIMESTAMPTZ '2026-11-30 11:07:00+00',
        TIMESTAMPTZ '2026-11-30 11:03:00+00',
        NULL::TIMESTAMPTZ,
        NULL::TIMESTAMPTZ,
        NULL::TEXT
    ),
    (
        'DEV6_FIXTURE: overdue pending incident',
        'DEV6_FIXTURE_Tariq',
        'PENDING',
        TIMESTAMPTZ '2026-12-01 12:02:00+00',
        TIMESTAMPTZ '2026-12-01 12:07:00+00',
        NULL::TIMESTAMPTZ,
        NULL::TIMESTAMPTZ,
        TIMESTAMPTZ '2026-12-01 12:08:00+00',
        NULL::TEXT
    )
) AS f(
    incident_note, responder_name, status, assigned_at,
    ack_deadline_at, acknowledged_at, completed_at,
    overdue_at, cancellation_reason
)
JOIN incidents i ON i.note = f.incident_note
JOIN responders r ON r.name = f.responder_name
CROSS JOIN (
    SELECT user_id FROM app_user WHERE username = 'admin1'
) AS admin
WHERE NOT EXISTS (
    SELECT 1
    FROM assignment a
    WHERE a.incident_id = i.id
      AND a.responder_id = r.id
      AND a.assigned_at = f.assigned_at
);

COMMIT;
