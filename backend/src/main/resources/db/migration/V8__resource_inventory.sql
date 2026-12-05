
CREATE TABLE resource (
    resource_id BIGSERIAL PRIMARY KEY,

    owner_user_id BIGINT NOT NULL
        REFERENCES app_user(user_id),

    name VARCHAR(150) NOT NULL,

    type VARCHAR(30) NOT NULL
        CHECK (
            type IN (
                'LIFE_JACKET',
                'RESCUE_BOAT',
                'FIRE_EXTINGUISHER',
                'FIRST_AID_KIT',
                'OTHER'
            )
        ),

    capacity INTEGER NOT NULL
        CHECK (capacity > 0),

    available_quantity INTEGER NOT NULL
        CHECK (
            available_quantity >= 0
            AND available_quantity <= capacity
        ),

    status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE'
        CHECK (
            status IN (
                'AVAILABLE',
                'IN_USE',
                'MAINTENANCE'
            )
        ),

    latitude DOUBLE PRECISION NOT NULL
        CHECK (latitude BETWEEN -90 AND 90),

    longitude DOUBLE PRECISION NOT NULL
        CHECK (longitude BETWEEN -180 AND 180)
);


CREATE TABLE resource_verification (
    verification_id BIGSERIAL PRIMARY KEY,

    resource_id BIGINT NOT NULL
        REFERENCES resource(resource_id),

    verified_by BIGINT NOT NULL
        REFERENCES app_user(user_id),

    verification_status VARCHAR(20) NOT NULL
        CHECK (
            verification_status IN (
                'VERIFIED',
                'REJECTED'
            )
        ),

    verified_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    remarks TEXT
);


CREATE INDEX idx_resource_owner
    ON resource(owner_user_id);

CREATE INDEX idx_resource_verification_resource
    ON resource_verification(resource_id);

CREATE INDEX idx_resource_verification_latest
    ON resource_verification(
        resource_id,
        verified_at DESC,
        verification_id DESC
    );
