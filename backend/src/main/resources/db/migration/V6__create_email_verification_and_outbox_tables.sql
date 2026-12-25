-- ============================================================
-- V6: Email Verification & Transactional Email Outbox
-- ============================================================

-- Enforce mandatory email verification for existing accounts.
-- Do not fabricate email_verified_at.
-- Do not modify non-ACTIVE accounts.

UPDATE users
SET
    status = 'PENDING_VERIFICATION',
    updated_at = CURRENT_TIMESTAMP
WHERE status = 'ACTIVE'
  AND email_verified_at IS NULL;

-- Enforce the invariant for future database writes.
ALTER TABLE users
    ADD CONSTRAINT ck_users_active_requires_verified_email
    CHECK (
        status <> 'ACTIVE'
        OR email_verified_at IS NOT NULL
    );

-- Email verification token records.
-- Only SHA-256 hashes are persisted.

CREATE TABLE email_verification_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    user_id UUID NOT NULL
        REFERENCES users(id) ON DELETE CASCADE,

    token_hash CHAR(64) NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    expires_at TIMESTAMPTZ NOT NULL,

    consumed_at TIMESTAMPTZ,

    revoked_at TIMESTAMPTZ,

    CONSTRAINT uk_email_verification_token_hash
        UNIQUE (token_hash),

    CONSTRAINT ck_email_verification_token_hash_format
        CHECK (token_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_email_verification_token_expiry
        CHECK (expires_at > created_at),

    CONSTRAINT ck_email_verification_token_terminal_state
        CHECK (
            consumed_at IS NULL
            OR revoked_at IS NULL
        )
);

CREATE UNIQUE INDEX uk_email_verification_one_active_per_user
    ON email_verification_tokens(user_id)
    WHERE consumed_at IS NULL
      AND revoked_at IS NULL;

CREATE INDEX idx_email_verification_user_id
    ON email_verification_tokens(user_id);

CREATE INDEX idx_email_verification_expiry
    ON email_verification_tokens(expires_at);

-- Transactional email outbox.
-- Sensitive payload is AES-256-GCM encrypted by the application.

CREATE TABLE email_outbox (
    id UUID PRIMARY KEY,

    event_type VARCHAR(80) NOT NULL,

    aggregate_id UUID NOT NULL
        REFERENCES users(id) ON DELETE CASCADE,

    recipient_email VARCHAR(320) NOT NULL,

    payload_ciphertext BYTEA,

    payload_nonce BYTEA,

    encryption_key_version VARCHAR(50) NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',

    attempt_count INTEGER NOT NULL DEFAULT 0,

    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    locked_at TIMESTAMPTZ,

    sent_at TIMESTAMPTZ,

    last_error VARCHAR(1000),

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_email_outbox_status
        CHECK (
            status IN (
                'PENDING',
                'PROCESSING',
                'SENT',
                'FAILED'
            )
        ),

    CONSTRAINT ck_email_outbox_attempt_count
        CHECK (attempt_count >= 0),

    CONSTRAINT ck_email_outbox_nonce_length
        CHECK (
            payload_nonce IS NULL
            OR octet_length(payload_nonce) = 12
        ),

    CONSTRAINT ck_email_outbox_payload_state
        CHECK (
            (
                status IN ('PENDING', 'PROCESSING')
                AND payload_ciphertext IS NOT NULL
                AND octet_length(payload_ciphertext) > 0
                AND payload_nonce IS NOT NULL
            )
            OR
            (
                status IN ('SENT', 'FAILED')
                AND payload_ciphertext IS NULL
                AND payload_nonce IS NULL
            )
        ),

    CONSTRAINT ck_email_outbox_sent_timestamp
        CHECK (
            (status = 'SENT' AND sent_at IS NOT NULL)
            OR
            (status <> 'SENT' AND sent_at IS NULL)
        )
);

CREATE INDEX idx_email_outbox_pending
    ON email_outbox(available_at, created_at)
    WHERE status = 'PENDING';

CREATE INDEX idx_email_outbox_processing
    ON email_outbox(locked_at)
    WHERE status = 'PROCESSING';

CREATE INDEX idx_email_outbox_aggregate
    ON email_outbox(aggregate_id);
