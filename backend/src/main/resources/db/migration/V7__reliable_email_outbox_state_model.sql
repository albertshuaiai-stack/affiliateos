-- ============================================================
-- V7: Reliable Email Outbox State Model
-- ============================================================

-- Separate worker claims from actual provider delivery attempts.
ALTER TABLE email_outbox
    ADD COLUMN claim_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN delivery_attempt_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN lease_until TIMESTAMPTZ,
    ADD COLUMN claim_token UUID;

-- Preserve historical claim counts.
-- No dispatcher/provider existed before this migration, so
-- historical PROCESSING rows are safely returned to PENDING.
UPDATE email_outbox
SET
    claim_count = attempt_count,
    status = 'PENDING',
    locked_at = NULL
WHERE status = 'PROCESSING';

-- Expand the terminal state model.
ALTER TABLE email_outbox
    DROP CONSTRAINT ck_email_outbox_status;

ALTER TABLE email_outbox
    ADD CONSTRAINT ck_email_outbox_status
    CHECK (
        status IN (
            'PENDING',
            'PROCESSING',
            'SENT',
            'FAILED',
            'CANCELLED'
        )
    );

-- Validate the new counters.
ALTER TABLE email_outbox
    ADD CONSTRAINT ck_email_outbox_claim_count
        CHECK (claim_count >= 0),
    ADD CONSTRAINT ck_email_outbox_delivery_attempt_count
        CHECK (delivery_attempt_count >= 0);

-- Processing messages must have a valid lease and ownership token.
-- All other states must have no active lease or claim ownership.
ALTER TABLE email_outbox
    ADD CONSTRAINT ck_email_outbox_lease_state
    CHECK (
        (
            status = 'PROCESSING'
            AND locked_at IS NOT NULL
            AND lease_until IS NOT NULL
            AND lease_until > locked_at
            AND claim_token IS NOT NULL
        )
        OR
        (
            status <> 'PROCESSING'
            AND locked_at IS NULL
            AND lease_until IS NULL
            AND claim_token IS NULL
        )
    );

-- Pending/processing messages retain encrypted payload.
-- Sent/failed/cancelled messages must clear encrypted payload.
ALTER TABLE email_outbox
    DROP CONSTRAINT ck_email_outbox_payload_state;

ALTER TABLE email_outbox
    ADD CONSTRAINT ck_email_outbox_payload_state
    CHECK (
        (
            status IN ('PENDING', 'PROCESSING')
            AND payload_ciphertext IS NOT NULL
            AND octet_length(payload_ciphertext) > 0
            AND payload_nonce IS NOT NULL
        )
        OR
        (
            status IN ('SENT', 'FAILED', 'CANCELLED')
            AND payload_ciphertext IS NULL
            AND payload_nonce IS NULL
        )
    );

-- Lease expiration lookup.
DROP INDEX idx_email_outbox_processing;

CREATE INDEX idx_email_outbox_processing
    ON email_outbox(lease_until)
    WHERE status = 'PROCESSING';
