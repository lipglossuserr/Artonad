-- V10: Optional push notification device tokens
-- Owner: Dev2
-- In-app polling remains the required channel; this only stores tokens.

CREATE TABLE device_token (
    device_id BIGSERIAL PRIMARY KEY,

    user_id BIGINT NOT NULL
        REFERENCES app_user(user_id),

    token TEXT NOT NULL,

    platform VARCHAR(20) NOT NULL
        CHECK (platform IN ('ANDROID')),

    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_device_token_token UNIQUE (token)
);

CREATE INDEX idx_device_token_user
ON device_token (user_id);