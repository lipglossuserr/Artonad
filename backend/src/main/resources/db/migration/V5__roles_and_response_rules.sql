-- V5: Sprint 2 roles and response rules
-- Owner: Dev2

-- Extend existing user roles
ALTER TABLE app_user
DROP CONSTRAINT chk_app_user_role;

ALTER TABLE app_user
    ADD CONSTRAINT chk_app_user_role
        CHECK (role IN (
                        'TOURIST',
                        'ADMIN',
                        'RESPONDER',
                        'COORDINATOR'
            ));

-- Emergency response rules
CREATE TABLE response_rule (
                               rule_id BIGSERIAL PRIMARY KEY,

                               incident_type VARCHAR(20) NOT NULL
                                   CHECK (incident_type IN ('FIRE', 'DROWNING')),

                               search_radius_km NUMERIC(8,3) NOT NULL
                                   CHECK (search_radius_km > 0),

                               ack_timeout_min INTEGER NOT NULL
                                   CHECK (ack_timeout_min > 0),

                               escalation_level INTEGER NOT NULL DEFAULT 1
                                   CHECK (escalation_level > 0),

                               is_active BOOLEAN NOT NULL DEFAULT TRUE
);

-- Only one active rule per emergency type
CREATE UNIQUE INDEX uq_active_response_rule
    ON response_rule (incident_type)
    WHERE is_active = TRUE;

-- Default demonstration rules
INSERT INTO response_rule (
    incident_type,
    search_radius_km,
    ack_timeout_min,
    escalation_level,
    is_active
)
VALUES
    ('FIRE', 5, 5, 1, TRUE),
    ('DROWNING', 5, 5, 1, TRUE);