-- TEST ONLY
-- Minimal domain schema for independent Dev2 tests.
-- Not a replacement for Dev1's actual V6 migration.

CREATE TABLE assignment (
    assignment_id BIGSERIAL PRIMARY KEY,
    incident_id BIGINT NOT NULL REFERENCES incidents(id),
    responder_id BIGINT NOT NULL REFERENCES responders(id),
    assigned_by BIGINT REFERENCES app_user(user_id),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ack_deadline_at TIMESTAMPTZ NOT NULL,
    acknowledged_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    overdue_at TIMESTAMPTZ
);

CREATE TABLE domain_event (
    event_id BIGSERIAL PRIMARY KEY,
    type VARCHAR(50) NOT NULL,
    incident_id BIGINT NOT NULL REFERENCES incidents(id),
    assignment_id BIGINT REFERENCES assignment(assignment_id),
    actor_user_id BIGINT REFERENCES app_user(user_id),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at TIMESTAMPTZ,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb
);

-- Simulated users for SQL testing only

INSERT INTO app_user
    (user_id, name, username, password_hash, role)
VALUES
    (10001, 'Test Responder', 'fixture_responder',
        'unused-test-hash', 'RESPONDER'),
    (10002, 'Test Coordinator', 'fixture_coordinator',
        'unused-test-hash', 'COORDINATOR');

INSERT INTO responders
    (id, name, role, available, lat, lng)
VALUES
    (10001, 'Test Responder', 'FIREFIGHTER',
        TRUE, 23.81, 90.41);

INSERT INTO incidents
    (id, type, severity, people_count, lat, lng, status)
VALUES
    (10001, 'FIRE', 'HIGH', 2,
        23.81, 90.41, 'ASSIGNED');

INSERT INTO assignment
    (assignment_id, incident_id, responder_id,
     assigned_by, ack_deadline_at)
VALUES
    (10001, 10001, 10001, 10002,
        CURRENT_TIMESTAMP + INTERVAL '5 minutes');

INSERT INTO domain_event
    (event_id, type, incident_id, assignment_id, actor_user_id)
VALUES
    (10001, 'ASSIGNMENT_CREATED', 10001, 10001, 10002);

-- DEV2_TIMELINE_FIXTURE
-- Test-only responder account linkage

ALTER TABLE responders
ADD COLUMN user_id BIGINT UNIQUE
REFERENCES app_user(user_id);

UPDATE responders
SET user_id = 10001
WHERE id = 10001;

INSERT INTO app_user
    (user_id, name, username, password_hash, role)
VALUES
    (10003, 'Test Reporter', 'fixture_reporter',
     'unused-test-hash', 'TOURIST');

UPDATE incidents
SET reporter_id = 10003
WHERE id = 10001;

CREATE TABLE incident_log (
    log_id BIGSERIAL PRIMARY KEY,
    incident_id BIGINT NOT NULL REFERENCES incidents(id),
    user_id BIGINT REFERENCES app_user(user_id),
    action VARCHAR(50) NOT NULL,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    logged_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO incident_log
    (log_id, incident_id, user_id, action, details, logged_at)
VALUES
    (102, 10001, 10002, 'ASSIGNMENT_CREATED',
     '{"fromStatus":"REPORTED","toStatus":"ASSIGNED"}',
     '2026-11-24T09:00:00Z'),
    (101, 10001, NULL, 'ACK_OVERDUE',
     '{"fromStatus":"ASSIGNED","toStatus":"ASSIGNED"}',
     '2026-11-24T09:05:00Z');

INSERT INTO incidents
    (id, type, severity, people_count, lat, lng)
VALUES
    (10002, 'FIRE', 'LOW', 1, 23.81, 90.41);

-- DEV2_PAYLOAD_FIXTURE
-- Shared event payload agreed with Dev1

UPDATE domain_event
SET payload = jsonb_build_object(
    'assignmentStatus', 'PENDING',
    'incidentStatus', 'ASSIGNED',
    'assigneeUserId', 10001,
    'reporterUserId', 10003
)
WHERE event_id = 10001;
