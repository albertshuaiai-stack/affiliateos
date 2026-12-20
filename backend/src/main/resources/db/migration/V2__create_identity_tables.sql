CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    email VARCHAR(320) NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,

    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',

    email_verified_at TIMESTAMPTZ,
    last_login_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted_at TIMESTAMPTZ,

    CONSTRAINT ck_users_email
        CHECK (length(trim(email)) > 3),
    CONSTRAINT ck_users_display_name
        CHECK (length(trim(display_name)) > 0),
    CONSTRAINT ck_users_status
        CHECK (
            status IN (
                'ACTIVE',
                'PENDING_VERIFICATION',
                'LOCKED',
                'DISABLED',
                'DELETED'
            )
        )
);

CREATE UNIQUE INDEX uk_users_email_lower
    ON users (lower(email));

CREATE INDEX idx_users_status
    ON users(status);

CREATE INDEX idx_users_created_at
    ON users(created_at DESC);
