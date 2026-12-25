-- V6__responders_capabilities_assignments.sql  (owner: Dev1, Sprint 2)
-- Needs Dev2's V5 (extended app_user roles, response_rule).
-- NEVER edit after sharing; fixes go in a NEW migration with the next free version.

-- 1. Responder profile: nullable, unique account link + metadata ----------------
ALTER TABLE responders
    ADD COLUMN user_id             BIGINT,
    ADD COLUMN team_name           VARCHAR(100),
    ADD COLUMN location_updated_at TIMESTAMPTZ;

ALTER TABLE responders
    ADD CONSTRAINT uq_responders_user UNIQUE (user_id),          -- many NULLs allowed
    ADD CONSTRAINT fk_responders_user FOREIGN KEY (user_id) REFERENCES app_user (user_id);

-- 2. Capabilities ------------------------------------------------------------
CREATE TABLE responder_capability (
                                      responder_id     BIGINT      NOT NULL REFERENCES responders (id) ON DELETE CASCADE,
                                      capability_code  VARCHAR(30) NOT NULL,
                                      certification_no VARCHAR(60),
                                      valid_until      DATE,
                                      PRIMARY KEY (responder_id, capability_code),
                                      CONSTRAINT chk_capability_code
                                          CHECK (capability_code IN ('water_rescue', 'firefighting', 'first_aid', 'boat_operation', 'other'))
);

-- Backfill from the legacy role. A role outside these two fails loudly (NOT NULL), which is intended.
INSERT INTO responder_capability (responder_id, capability_code)
SELECT id,
       CASE role WHEN 'LIFEGUARD' THEN 'water_rescue'
                 WHEN 'FIREFIGHTER' THEN 'firefighting' END
FROM responders;

-- 3. Incidents: rule link, resolved_at, wider status list ---------------------
ALTER TABLE incidents
    ADD COLUMN rule_id     BIGINT REFERENCES response_rule (rule_id),   -- nullable on purpose
    ADD COLUMN resolved_at TIMESTAMPTZ;

UPDATE incidents i
SET rule_id = (SELECT r.rule_id FROM response_rule r WHERE r.incident_type = i.type AND r.is_active)
WHERE i.rule_id IS NULL;

ALTER TABLE incidents DROP CONSTRAINT chk_incidents_status;
ALTER TABLE incidents ADD CONSTRAINT chk_incidents_status
    CHECK (status IN ('REPORTED', 'ASSIGNED', 'ACCEPTED', 'EN_ROUTE', 'ON_SCENE', 'DECLINED', 'RESOLVED'));
ALTER TABLE incidents ADD CONSTRAINT chk_incidents_resolved_at
    CHECK (resolved_at IS NULL OR status = 'RESOLVED');

CREATE INDEX idx_incidents_status_created ON incidents (status, created_at DESC);

-- 4. Assignment ---------------------------------------------------------------
CREATE TABLE assignment (
                            assignment_id       BIGSERIAL PRIMARY KEY,
                            incident_id         BIGINT      NOT NULL REFERENCES incidents (id),
                            responder_id        BIGINT      NOT NULL REFERENCES responders (id),
                            assigned_by         BIGINT      NOT NULL REFERENCES app_user (user_id),
                            assigned_role       VARCHAR(10) NOT NULL DEFAULT 'LEAD',
                            status              VARCHAR(20) NOT NULL DEFAULT 'PENDING',
                            assigned_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
                            ack_deadline_at     TIMESTAMPTZ NOT NULL,
                            acknowledged_at     TIMESTAMPTZ,
                            completed_at        TIMESTAMPTZ,
                            overdue_at          TIMESTAMPTZ,
                            cancellation_reason TEXT,
                            CONSTRAINT chk_assignment_role   CHECK (assigned_role IN ('LEAD', 'SUPPORT')),
                            CONSTRAINT chk_assignment_status
                                CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'CANCELLED', 'EN_ROUTE', 'ON_SCENE', 'COMPLETED')),
                            CONSTRAINT chk_assignment_cancel_reason
                                CHECK (status <> 'CANCELLED' OR (cancellation_reason IS NOT NULL AND btrim(cancellation_reason) <> ''))
);

-- Last line of defence against double booking (the service checks first, these decide races).
CREATE UNIQUE INDEX uq_assignment_active_responder ON assignment (responder_id)
    WHERE status IN ('PENDING', 'ACCEPTED', 'EN_ROUTE', 'ON_SCENE');
CREATE UNIQUE INDEX uq_assignment_active_incident ON assignment (incident_id)
    WHERE status IN ('PENDING', 'ACCEPTED', 'EN_ROUTE', 'ON_SCENE') AND assigned_role = 'LEAD';

CREATE INDEX idx_assignment_incident ON assignment (incident_id, assigned_at DESC);
CREATE INDEX idx_assignment_responder ON assignment (responder_id, assigned_at DESC);
CREATE INDEX idx_assignment_pending_deadline ON assignment (ack_deadline_at)
    WHERE status = 'PENDING' AND overdue_at IS NULL;

-- 5. Audit log (append-only) and transactional outbox ---------------------------
CREATE TABLE incident_log (
                              log_id      BIGSERIAL PRIMARY KEY,
                              incident_id BIGINT       NOT NULL REFERENCES incidents (id),
                              user_id     BIGINT       REFERENCES app_user (user_id),          -- NULL = system
                              action      VARCHAR(40)  NOT NULL,
                              details     JSONB        NOT NULL DEFAULT '{}'::jsonb,
                              logged_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_incident_log_incident ON incident_log (incident_id, logged_at, log_id);

CREATE FUNCTION incident_log_is_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'incident_log is append-only';
END;
$$;
CREATE TRIGGER trg_incident_log_append_only
    BEFORE UPDATE OR DELETE ON incident_log
    FOR EACH ROW EXECUTE FUNCTION incident_log_is_append_only();

CREATE TABLE domain_event (
                              event_id       BIGSERIAL PRIMARY KEY,
                              type           VARCHAR(40)  NOT NULL,
                              incident_id    BIGINT       NOT NULL REFERENCES incidents (id),
                              assignment_id  BIGINT       REFERENCES assignment (assignment_id),
                              actor_user_id  BIGINT       REFERENCES app_user (user_id),
                              occurred_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
                              processed_at   TIMESTAMPTZ,
                              payload        JSONB        NOT NULL DEFAULT '{}'::jsonb,
                              CONSTRAINT chk_domain_event_type CHECK (type IN (
                                                                               'ASSIGNMENT_CREATED', 'ASSIGNMENT_ACCEPTED', 'ASSIGNMENT_DECLINED', 'ASSIGNMENT_CANCELLED',
                                                                               'ASSIGNMENT_PROGRESS_UPDATED', 'INCIDENT_RESOLVED', 'ACK_OVERDUE'))
);
CREATE INDEX idx_domain_event_unprocessed ON domain_event (event_id) WHERE processed_at IS NULL;