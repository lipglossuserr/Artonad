-- V7: Notifications and escalation
-- Owner: Dev2
-- Requires Dev1's V6 domain migration

CREATE TABLE notification (
    notification_id BIGSERIAL PRIMARY KEY,

    event_id BIGINT NOT NULL
        REFERENCES domain_event(event_id),

    incident_id BIGINT NOT NULL
        REFERENCES incidents(id),

    recipient_user_id BIGINT NOT NULL
        REFERENCES app_user(user_id),

    channel VARCHAR(20) NOT NULL DEFAULT 'IN_APP'
        CHECK (channel = 'IN_APP'),

    type VARCHAR(50) NOT NULL,

    message TEXT NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    sent_at TIMESTAMPTZ,

    read_at TIMESTAMPTZ,

    delivery_status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (delivery_status IN ('PENDING', 'SENT', 'FAILED')),

    retry_count INTEGER NOT NULL DEFAULT 0
        CHECK (retry_count >= 0),

    CONSTRAINT uq_notification_event_recipient
        UNIQUE (event_id, recipient_user_id)
);

CREATE INDEX idx_notification_recipient_read
ON notification (recipient_user_id, read_at);

CREATE INDEX idx_notification_recipient_created
ON notification (recipient_user_id, created_at DESC);

CREATE TABLE escalation (
    escalation_id BIGSERIAL PRIMARY KEY,

    assignment_id BIGINT NOT NULL
        REFERENCES assignment(assignment_id),

    to_responder_id BIGINT
        REFERENCES responders(id),

    level INTEGER NOT NULL DEFAULT 1
        CHECK (level > 0),

    reason TEXT NOT NULL,

    escalated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_escalation_assignment_level
        UNIQUE (assignment_id, level)
);

-- Dev2 outbox retry tracking

CREATE TABLE notification_event_retry (
    event_id BIGINT PRIMARY KEY
        REFERENCES domain_event(event_id),

    failure_count INTEGER NOT NULL DEFAULT 1
        CHECK (failure_count > 0),

    next_retry_at TIMESTAMPTZ NOT NULL,

    dead_lettered_at TIMESTAMPTZ,

    updated_at TIMESTAMPTZ NOT NULL
        DEFAULT CURRENT_TIMESTAMP
);
