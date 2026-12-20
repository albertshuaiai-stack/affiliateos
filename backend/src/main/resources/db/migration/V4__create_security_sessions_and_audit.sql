CREATE TABLE refresh_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    user_id UUID NOT NULL
        REFERENCES users(id) ON DELETE CASCADE,

    family_id UUID NOT NULL,

    token_hash VARCHAR(128) NOT NULL UNIQUE,

    parent_session_id UUID
        REFERENCES refresh_sessions(id) ON DELETE SET NULL,

    replaced_by_session_id UUID
        REFERENCES refresh_sessions(id) ON DELETE SET NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,

    consumed_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,

    device_name VARCHAR(200),
    ip_address INET,
    user_agent VARCHAR(1024),

    CONSTRAINT ck_refresh_expiry
        CHECK (expires_at > created_at),

    CONSTRAINT ck_refresh_parent
        CHECK (parent_session_id IS NULL OR parent_session_id <> id)
);

CREATE INDEX idx_refresh_sessions_user
    ON refresh_sessions(user_id);

CREATE INDEX idx_refresh_sessions_family
    ON refresh_sessions(family_id);

CREATE INDEX idx_refresh_sessions_active
    ON refresh_sessions(user_id, expires_at)
    WHERE consumed_at IS NULL AND revoked_at IS NULL;

CREATE TABLE audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    actor_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    workspace_id UUID REFERENCES workspaces(id) ON DELETE SET NULL,

    action VARCHAR(120) NOT NULL,
    resource_type VARCHAR(100),
    resource_id VARCHAR(128),

    outcome VARCHAR(20) NOT NULL DEFAULT 'SUCCESS',

    ip_address INET,
    user_agent VARCHAR(1024),

    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_audit_action
        CHECK (length(trim(action)) > 0),

    CONSTRAINT ck_audit_outcome
        CHECK (outcome IN ('SUCCESS', 'FAILURE', 'DENIED'))
);

CREATE INDEX idx_audit_workspace_created
    ON audit_logs(workspace_id, created_at DESC);

CREATE INDEX idx_audit_actor_created
    ON audit_logs(actor_user_id, created_at DESC);

CREATE INDEX idx_audit_action_created
    ON audit_logs(action, created_at DESC);
