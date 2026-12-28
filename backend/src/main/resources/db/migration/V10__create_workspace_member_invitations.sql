CREATE TABLE workspace_member_invitations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    workspace_id UUID NOT NULL REFERENCES workspaces(id),
    invited_user_id UUID NOT NULL REFERENCES users(id),
    invited_by UUID REFERENCES users(id) ON DELETE SET NULL,

    token_hash CHAR(64) NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    accepted_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_workspace_member_invitation_token_hash
        UNIQUE (token_hash),

    CONSTRAINT ck_workspace_member_invitation_token_hash
        CHECK (token_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_workspace_member_invitation_status
        CHECK (status IN ('PENDING', 'ACCEPTED', 'REVOKED')),

    CONSTRAINT ck_workspace_member_invitation_expiry
        CHECK (expires_at > created_at),

    CONSTRAINT ck_workspace_member_invitation_terminal_state
        CHECK (
            (status = 'PENDING' AND accepted_at IS NULL AND revoked_at IS NULL)
            OR
            (status = 'ACCEPTED' AND accepted_at IS NOT NULL AND revoked_at IS NULL)
            OR
            (status = 'REVOKED' AND accepted_at IS NULL AND revoked_at IS NOT NULL)
        )
);

CREATE UNIQUE INDEX uk_workspace_member_invitation_pending
    ON workspace_member_invitations(workspace_id, invited_user_id)
    WHERE status = 'PENDING';

CREATE INDEX idx_workspace_member_invitation_user
    ON workspace_member_invitations(invited_user_id);

CREATE INDEX idx_workspace_member_invitation_workspace
    ON workspace_member_invitations(workspace_id);
