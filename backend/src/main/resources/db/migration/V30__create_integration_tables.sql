-- ============================================================
-- V30: Integration Hub (4.11 Phase 1) tables
-- Global provider catalog + tenant tables (connections, credentials, oauth states,
-- sync runs, webhook endpoints, webhook deliveries).
-- Phase 1 scope (P1-05): OAuth/Webhook tables are created here but their APIs and
-- flows are NOT enabled yet (no endpoints until the first provider that needs them).
-- Tenant isolation: workspace_id NOT NULL, UNIQUE (id, workspace_id), composite FKs.
-- V1-V29 are not modified.
-- ============================================================

-- ---------- global provider catalog (no workspace_id; seeded by V31) ----------
CREATE TABLE integration_providers (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code varchar(60) NOT NULL,
    name varchar(160) NOT NULL,
    kind varchar(20) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    auth_types jsonb NOT NULL DEFAULT '[]'::jsonb,
    capabilities jsonb NOT NULL DEFAULT '{}'::jsonb,
    rate_limit_per_minute int NULL,
    rate_limit_per_day int NULL,
    max_retry_attempts int NOT NULL DEFAULT 3,
    base_backoff_seconds int NOT NULL DEFAULT 1,
    max_backoff_seconds int NOT NULL DEFAULT 60,
    connect_timeout_ms int NOT NULL DEFAULT 5000,
    read_timeout_ms int NOT NULL DEFAULT 15000,
    webhook_signature_scheme varchar(30) NOT NULL DEFAULT 'NONE',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_integration_providers_code UNIQUE (code),
    CONSTRAINT ck_integration_providers_code CHECK (code ~ '^[a-z0-9][a-z0-9_-]{1,59}$'),
    CONSTRAINT ck_integration_providers_kind CHECK (kind IN ('AD_PLATFORM', 'CONTENT_PLATFORM', 'ANALYTICS', 'OTHER')),
    CONSTRAINT ck_integration_providers_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_integration_providers_rate_min CHECK (rate_limit_per_minute IS NULL OR rate_limit_per_minute > 0),
    CONSTRAINT ck_integration_providers_rate_day CHECK (rate_limit_per_day IS NULL OR rate_limit_per_day > 0),
    CONSTRAINT ck_integration_providers_retry CHECK (max_retry_attempts BETWEEN 1 AND 10),
    CONSTRAINT ck_integration_providers_backoff CHECK (base_backoff_seconds BETWEEN 1 AND 60 AND max_backoff_seconds BETWEEN 1 AND 600),
    CONSTRAINT ck_integration_providers_timeouts CHECK (connect_timeout_ms BETWEEN 500 AND 60000 AND read_timeout_ms BETWEEN 500 AND 120000),
    CONSTRAINT ck_integration_providers_webhook_scheme CHECK (webhook_signature_scheme IN ('NONE', 'HMAC_SHA256'))
);

-- ---------- workspace integration connections ----------
CREATE TABLE integration_connections (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces (id) ON DELETE RESTRICT,
    provider_id uuid NOT NULL REFERENCES integration_providers (id) ON DELETE RESTRICT,
    name varchar(120) NOT NULL,
    external_account_id varchar(255) NULL,
    config jsonb NOT NULL DEFAULT '{}'::jsonb,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    last_attempt_at timestamptz NULL,
    last_success_at timestamptz NULL,
    last_error_code varchar(60) NULL,
    last_error_summary varchar(500) NULL,
    created_by uuid NULL REFERENCES users (id) ON DELETE SET NULL,
    updated_by uuid NULL REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_integration_connections_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_integration_connections_name UNIQUE (workspace_id, provider_id, name),
    CONSTRAINT ck_integration_connections_name CHECK (length(btrim(name)) BETWEEN 1 AND 120),
    CONSTRAINT ck_integration_connections_status CHECK (status IN ('ACTIVE', 'DISABLED', 'ERROR')),
    CONSTRAINT ck_integration_connections_config_size CHECK (pg_column_size(config) <= 8192)
);
CREATE UNIQUE INDEX uk_integration_connections_external
    ON integration_connections (workspace_id, provider_id, external_account_id)
    WHERE external_account_id IS NOT NULL;
CREATE INDEX ix_integration_connections_ws_provider ON integration_connections (workspace_id, provider_id);
CREATE INDEX ix_integration_connections_ws_status ON integration_connections (workspace_id, status);

-- ---------- encrypted credential vault (ciphertext only, never plaintext) ----------
CREATE TABLE integration_credentials (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces (id) ON DELETE RESTRICT,
    connection_id uuid NOT NULL,
    credential_kind varchar(40) NOT NULL,
    credential_schema_version int NOT NULL DEFAULT 1,
    payload_ciphertext bytea NOT NULL,
    payload_nonce bytea NOT NULL,
    key_version varchar(50) NOT NULL,
    version int NOT NULL DEFAULT 1,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    expires_at timestamptz NULL,
    last_refreshed_at timestamptz NULL,
    last_rotated_at timestamptz NULL,
    created_by uuid NULL REFERENCES users (id) ON DELETE SET NULL,
    updated_by uuid NULL REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_integration_credentials_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_integration_credentials_version UNIQUE (connection_id, credential_kind, version),
    CONSTRAINT fk_integration_credentials_connection
        FOREIGN KEY (connection_id, workspace_id) REFERENCES integration_connections (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_integration_credentials_kind CHECK (credential_kind ~ '^[A-Z][A-Z0-9_]{1,39}$'),
    CONSTRAINT ck_integration_credentials_schema_version CHECK (credential_schema_version >= 1),
    CONSTRAINT ck_integration_credentials_ciphertext CHECK (octet_length(payload_ciphertext) > 0),
    CONSTRAINT ck_integration_credentials_nonce CHECK (octet_length(payload_nonce) = 12),
    CONSTRAINT ck_integration_credentials_key_version CHECK (length(btrim(key_version)) BETWEEN 1 AND 50),
    CONSTRAINT ck_integration_credentials_version CHECK (version >= 1),
    CONSTRAINT ck_integration_credentials_status CHECK (status IN ('ACTIVE', 'REVOKED', 'EXPIRED'))
);
CREATE UNIQUE INDEX uk_integration_credentials_active
    ON integration_credentials (connection_id, credential_kind)
    WHERE status = 'ACTIVE';
CREATE INDEX ix_integration_credentials_ws ON integration_credentials (workspace_id);
CREATE INDEX ix_integration_credentials_conn_kind_version
    ON integration_credentials (connection_id, credential_kind, version DESC);
CREATE INDEX ix_integration_credentials_refresh_scan
    ON integration_credentials (status, expires_at)
    WHERE status = 'ACTIVE' AND expires_at IS NOT NULL;

-- ---------- OAuth state/PKCE (table created; OAuth flow NOT enabled in Phase 1) ----------
CREATE TABLE integration_oauth_states (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces (id) ON DELETE RESTRICT,
    provider_id uuid NOT NULL REFERENCES integration_providers (id) ON DELETE RESTRICT,
    connection_id uuid NULL,
    state_hash char(64) NOT NULL,
    redirect_uri varchar(2048) NOT NULL,
    code_verifier_ciphertext bytea NOT NULL,
    code_verifier_nonce bytea NOT NULL,
    key_version varchar(50) NOT NULL,
    scopes varchar(500) NULL,
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz NULL,
    created_by uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_integration_oauth_states_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_integration_oauth_states_hash UNIQUE (state_hash),
    CONSTRAINT fk_integration_oauth_states_connection
        FOREIGN KEY (connection_id, workspace_id) REFERENCES integration_connections (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_integration_oauth_states_hash CHECK (state_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_integration_oauth_states_verifier
        CHECK (octet_length(code_verifier_ciphertext) > 0 AND octet_length(code_verifier_nonce) = 12),
    CONSTRAINT ck_integration_oauth_states_expiry CHECK (expires_at > created_at)
);
CREATE INDEX ix_integration_oauth_states_ws_expires ON integration_oauth_states (workspace_id, expires_at);
CREATE INDEX ix_integration_oauth_states_unconsumed
    ON integration_oauth_states (expires_at)
    WHERE consumed_at IS NULL;

-- ---------- sync runs (also reused by 4.3.5 affiliate sync later) ----------
CREATE TABLE integration_sync_runs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces (id) ON DELETE RESTRICT,
    provider_id uuid NOT NULL REFERENCES integration_providers (id) ON DELETE RESTRICT,
    connection_id uuid NULL,
    network_account_id uuid NULL,
    source_module varchar(20) NOT NULL DEFAULT 'INTEGRATION',
    trigger varchar(20) NOT NULL DEFAULT 'MANUAL',
    workflow_run_id uuid NULL,
    idempotency_key varchar(200) NULL,
    status varchar(20) NOT NULL DEFAULT 'QUEUED',
    window_start timestamptz NULL,
    window_end timestamptz NULL,
    cursor_before text NULL,
    cursor_after text NULL,
    items_fetched int NOT NULL DEFAULT 0,
    items_created int NOT NULL DEFAULT 0,
    items_updated int NOT NULL DEFAULT 0,
    items_skipped int NOT NULL DEFAULT 0,
    items_failed int NOT NULL DEFAULT 0,
    attempt int NOT NULL DEFAULT 1,
    error_code varchar(60) NULL,
    error_summary varchar(500) NULL,
    started_at timestamptz NULL,
    finished_at timestamptz NULL,
    created_by uuid NULL REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_integration_sync_runs_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT fk_integration_sync_runs_connection
        FOREIGN KEY (connection_id, workspace_id) REFERENCES integration_connections (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_integration_sync_runs_account
        FOREIGN KEY (network_account_id, workspace_id) REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_integration_sync_runs_target CHECK (
        (connection_id IS NOT NULL AND network_account_id IS NULL)
        OR (connection_id IS NULL AND network_account_id IS NOT NULL)
    ),
    CONSTRAINT ck_integration_sync_runs_source CHECK (source_module IN ('INTEGRATION', 'AFFILIATE')),
    CONSTRAINT ck_integration_sync_runs_trigger CHECK (trigger IN ('MANUAL', 'SCHEDULE', 'EVENT', 'WORKFLOW')),
    CONSTRAINT ck_integration_sync_runs_status CHECK (status IN ('QUEUED', 'RUNNING', 'SUCCEEDED', 'PARTIAL', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_integration_sync_runs_counts CHECK (
        items_fetched >= 0 AND items_created >= 0 AND items_updated >= 0
        AND items_skipped >= 0 AND items_failed >= 0
    ),
    CONSTRAINT ck_integration_sync_runs_attempt CHECK (attempt BETWEEN 1 AND 10),
    CONSTRAINT ck_integration_sync_runs_window CHECK (window_start IS NULL OR window_end IS NULL OR window_start < window_end)
);
CREATE UNIQUE INDEX uk_integration_sync_runs_idem
    ON integration_sync_runs (workspace_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE UNIQUE INDEX uk_integration_sync_runs_active_connection
    ON integration_sync_runs (workspace_id, connection_id)
    WHERE connection_id IS NOT NULL AND status IN ('QUEUED', 'RUNNING');
CREATE UNIQUE INDEX uk_integration_sync_runs_active_account
    ON integration_sync_runs (workspace_id, network_account_id)
    WHERE network_account_id IS NOT NULL AND status IN ('QUEUED', 'RUNNING');
CREATE INDEX ix_integration_sync_runs_ws_started ON integration_sync_runs (workspace_id, started_at DESC, id);
CREATE INDEX ix_integration_sync_runs_conn_started ON integration_sync_runs (connection_id, started_at DESC);
CREATE INDEX ix_integration_sync_runs_ws_status ON integration_sync_runs (workspace_id, status);

-- ---------- inbound generic webhook endpoints (table created; API NOT enabled in Phase 1) ----------
CREATE TABLE integration_webhook_endpoints (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces (id) ON DELETE RESTRICT,
    provider_id uuid NOT NULL REFERENCES integration_providers (id) ON DELETE RESTRICT,
    label varchar(120) NOT NULL,
    endpoint_token_hash char(64) NOT NULL,
    token_version int NOT NULL DEFAULT 1,
    signature_scheme varchar(30) NOT NULL DEFAULT 'NONE',
    signing_secret_ciphertext bytea NULL,
    signing_secret_nonce bytea NULL,
    key_version varchar(50) NULL,
    timestamp_tolerance_seconds int NOT NULL DEFAULT 300,
    allowed_ip_cidrs jsonb NULL,
    rate_limit_per_minute int NOT NULL DEFAULT 120,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    last_received_at timestamptz NULL,
    rotated_at timestamptz NULL,
    created_by uuid NULL REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_integration_webhook_endpoints_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_integration_webhook_endpoints_token_hash UNIQUE (endpoint_token_hash),
    CONSTRAINT ck_integration_webhook_endpoints_label CHECK (length(btrim(label)) BETWEEN 1 AND 120),
    CONSTRAINT ck_integration_webhook_endpoints_token_hash CHECK (endpoint_token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_integration_webhook_endpoints_token_version CHECK (token_version >= 1),
    CONSTRAINT ck_integration_webhook_endpoints_scheme CHECK (signature_scheme IN ('NONE', 'HMAC_SHA256')),
    CONSTRAINT ck_integration_webhook_endpoints_signing CHECK (
        (signature_scheme = 'NONE'
            AND signing_secret_ciphertext IS NULL
            AND signing_secret_nonce IS NULL
            AND key_version IS NULL)
        OR (signature_scheme = 'HMAC_SHA256'
            AND signing_secret_ciphertext IS NOT NULL
            AND signing_secret_nonce IS NOT NULL
            AND octet_length(signing_secret_nonce) = 12
            AND key_version IS NOT NULL)
    ),
    CONSTRAINT ck_integration_webhook_endpoints_tolerance CHECK (timestamp_tolerance_seconds BETWEEN 30 AND 900),
    CONSTRAINT ck_integration_webhook_endpoints_rate CHECK (rate_limit_per_minute BETWEEN 1 AND 6000),
    CONSTRAINT ck_integration_webhook_endpoints_status CHECK (status IN ('ACTIVE', 'REVOKED')),
    CONSTRAINT ck_integration_webhook_endpoints_ip_cidrs CHECK (allowed_ip_cidrs IS NULL OR pg_column_size(allowed_ip_cidrs) <= 2048)
);
CREATE UNIQUE INDEX uk_integration_webhook_endpoints_label
    ON integration_webhook_endpoints (workspace_id, provider_id, label)
    WHERE status = 'ACTIVE';
CREATE INDEX ix_integration_webhook_endpoints_ws_provider ON integration_webhook_endpoints (workspace_id, provider_id);
CREATE INDEX ix_integration_webhook_endpoints_status ON integration_webhook_endpoints (status);

-- ---------- inbound webhook deliveries (raw envelope, dedupe, status) ----------
CREATE TABLE integration_webhook_deliveries (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces (id) ON DELETE RESTRICT,
    endpoint_id uuid NOT NULL,
    event_fingerprint char(64) NOT NULL,
    provider_event_id varchar(255) NULL,
    signature_result varchar(20) NOT NULL,
    remote_ip inet NULL,
    content_type varchar(100) NULL,
    payload_size_bytes int NOT NULL,
    raw_payload jsonb NULL,
    processing_status varchar(20) NOT NULL DEFAULT 'RECEIVED',
    attempts int NOT NULL DEFAULT 0,
    processed_at timestamptz NULL,
    error_code varchar(60) NULL,
    error_summary varchar(500) NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_integration_webhook_deliveries_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_integration_webhook_deliveries_dedupe UNIQUE (workspace_id, endpoint_id, event_fingerprint),
    CONSTRAINT fk_integration_webhook_deliveries_endpoint
        FOREIGN KEY (endpoint_id, workspace_id) REFERENCES integration_webhook_endpoints (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_integration_webhook_deliveries_fingerprint CHECK (event_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_integration_webhook_deliveries_signature CHECK (
        signature_result IN ('OK', 'NOT_REQUIRED', 'BAD_SIGNATURE', 'BAD_TIMESTAMP', 'MISSING_SIGNATURE')
    ),
    CONSTRAINT ck_integration_webhook_deliveries_status CHECK (
        processing_status IN ('RECEIVED', 'PROCESSING', 'PROCESSED', 'IGNORED', 'FAILED', 'REJECTED')
    ),
    CONSTRAINT ck_integration_webhook_deliveries_payload_size CHECK (payload_size_bytes >= 0),
    CONSTRAINT ck_integration_webhook_deliveries_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_integration_webhook_deliveries_payload CHECK (
        (signature_result IN ('OK', 'NOT_REQUIRED') AND raw_payload IS NOT NULL)
        OR (signature_result IN ('BAD_SIGNATURE', 'BAD_TIMESTAMP', 'MISSING_SIGNATURE') AND raw_payload IS NULL)
    )
);
CREATE INDEX ix_integration_webhook_deliveries_ws_created ON integration_webhook_deliveries (workspace_id, created_at DESC);
CREATE INDEX ix_integration_webhook_deliveries_status ON integration_webhook_deliveries (processing_status, created_at);
CREATE INDEX ix_integration_webhook_deliveries_endpoint_created ON integration_webhook_deliveries (endpoint_id, created_at DESC);
