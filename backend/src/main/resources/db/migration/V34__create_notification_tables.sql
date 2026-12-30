-- ============================================================
-- V34: 4.12.2 notification core (4.12 design §3.3.2-§3.3.6)
-- Tables: notification_templates (global catalog + seed), notifications (in-app
-- inbox / logical notification), notification_preferences (per-user overrides),
-- notification_deliveries and system_alert_channels (forward-compatible tables;
-- the EMAIL delivery worker and the internal system-alert API are NOT enabled
-- in Phase A).
-- V1-V33 are not modified.
-- ============================================================

-- ---------- global template catalog (code/channel/locale/version) ----------
CREATE TABLE notification_templates (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code varchar(80) NOT NULL,
    channel varchar(20) NOT NULL,
    locale varchar(16) NOT NULL DEFAULT 'en',
    version int NOT NULL,
    category varchar(30) NOT NULL,
    severity varchar(20) NOT NULL DEFAULT 'INFO',
    critical boolean NOT NULL DEFAULT false,
    subject varchar(200) NULL,
    body text NOT NULL,
    variables jsonb NOT NULL DEFAULT '[]'::jsonb,
    status varchar(20) NOT NULL DEFAULT 'DRAFT',
    created_by uuid NULL REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz NULL,
    retired_at timestamptz NULL,
    CONSTRAINT uk_notification_templates_version UNIQUE (code, channel, locale, version),
    CONSTRAINT ck_notification_templates_code CHECK (code ~ '^[A-Z][A-Z0-9_]{1,79}$'),
    CONSTRAINT ck_notification_templates_channel CHECK (channel IN ('EMAIL', 'IN_APP', 'SYSTEM_ALERT')),
    CONSTRAINT ck_notification_templates_category CHECK (category IN ('ACCOUNT', 'SECURITY', 'WORKSPACE', 'BILLING', 'USAGE', 'AGENT', 'SYSTEM', 'MARKETING')),
    CONSTRAINT ck_notification_templates_severity CHECK (severity IN ('INFO', 'WARNING', 'CRITICAL')),
    CONSTRAINT ck_notification_templates_version CHECK (version > 0),
    CONSTRAINT ck_notification_templates_body CHECK (length(btrim(body)) > 0 AND char_length(body) <= 20000),
    CONSTRAINT ck_notification_templates_variables CHECK (jsonb_typeof(variables) = 'array'),
    CONSTRAINT ck_notification_templates_status CHECK (status IN ('DRAFT', 'ACTIVE', 'RETIRED')),
    CONSTRAINT ck_notification_templates_published CHECK (status <> 'ACTIVE' OR published_at IS NOT NULL),
    CONSTRAINT ck_notification_templates_retired CHECK (status <> 'RETIRED' OR retired_at IS NOT NULL)
);
CREATE UNIQUE INDEX uk_notification_templates_active
    ON notification_templates (code, channel, locale)
    WHERE status = 'ACTIVE';

-- ---------- logical notifications (in-app inbox + source of future deliveries) ----------
CREATE TABLE notifications (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    recipient_user_id uuid NULL REFERENCES users (id) ON DELETE CASCADE,
    category varchar(30) NOT NULL,
    event_type varchar(80) NOT NULL,
    severity varchar(20) NOT NULL DEFAULT 'INFO',
    title varchar(200) NOT NULL,
    body text NOT NULL,
    data jsonb NOT NULL DEFAULT '{}'::jsonb,
    in_app_visible boolean NOT NULL DEFAULT true,
    status varchar(20) NOT NULL DEFAULT 'UNREAD',
    read_at timestamptz NULL,
    archived_at timestamptz NULL,
    dedup_key varchar(200) NULL,
    expires_at timestamptz NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_notifications_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT ck_notifications_category CHECK (category IN ('ACCOUNT', 'SECURITY', 'WORKSPACE', 'BILLING', 'USAGE', 'AGENT', 'SYSTEM', 'MARKETING')),
    CONSTRAINT ck_notifications_severity CHECK (severity IN ('INFO', 'WARNING', 'CRITICAL')),
    CONSTRAINT ck_notifications_event_type CHECK (event_type ~ '^[A-Z][A-Z0-9_]{1,79}$'),
    CONSTRAINT ck_notifications_title CHECK (length(btrim(title)) > 0),
    CONSTRAINT ck_notifications_body CHECK (length(btrim(body)) > 0 AND char_length(body) <= 4000),
    CONSTRAINT ck_notifications_data CHECK (jsonb_typeof(data) = 'object' AND pg_column_size(data) <= 8192),
    CONSTRAINT ck_notifications_status CHECK (status IN ('UNREAD', 'READ', 'ARCHIVED')),
    CONSTRAINT ck_notifications_read_state CHECK (
        (status = 'UNREAD' AND read_at IS NULL AND archived_at IS NULL)
        OR (status = 'READ' AND read_at IS NOT NULL AND archived_at IS NULL)
        OR (status = 'ARCHIVED' AND archived_at IS NOT NULL)
    ),
    CONSTRAINT ck_notifications_dedup_key CHECK (dedup_key IS NULL OR dedup_key ~ '^[A-Za-z0-9_.:-]{1,200}$')
);
CREATE UNIQUE INDEX uk_notifications_user_dedup
    ON notifications (recipient_user_id, COALESCE(workspace_id, '00000000-0000-0000-0000-000000000000'::uuid), dedup_key)
    WHERE dedup_key IS NOT NULL AND recipient_user_id IS NOT NULL;
CREATE UNIQUE INDEX uk_notifications_system_dedup
    ON notifications (dedup_key)
    WHERE dedup_key IS NOT NULL AND recipient_user_id IS NULL;
CREATE INDEX ix_notifications_recipient_status_created ON notifications (recipient_user_id, status, created_at DESC);
CREATE INDEX ix_notifications_ws_created ON notifications (workspace_id, created_at DESC);
CREATE INDEX ix_notifications_category_created ON notifications (category, created_at DESC);
CREATE INDEX ix_notifications_expires ON notifications (expires_at) WHERE status <> 'ARCHIVED';
CREATE INDEX ix_notifications_recipient_category_created ON notifications (recipient_user_id, category, created_at DESC);

-- ---------- per-user notification preferences (global default or workspace override) ----------
CREATE TABLE notification_preferences (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    workspace_id uuid NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    category varchar(30) NOT NULL,
    email_enabled boolean NOT NULL DEFAULT true,
    in_app_enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_notification_preferences_category CHECK (category IN ('ACCOUNT', 'SECURITY', 'WORKSPACE', 'BILLING', 'USAGE', 'AGENT', 'SYSTEM', 'MARKETING'))
);
CREATE UNIQUE INDEX uk_notification_preferences_scope
    ON notification_preferences (user_id, COALESCE(workspace_id, '00000000-0000-0000-0000-000000000000'::uuid), category);
CREATE INDEX ix_notification_preferences_user ON notification_preferences (user_id);

-- ---------- async deliveries (table created; EMAIL delivery worker NOT enabled in Phase A) ----------
CREATE TABLE notification_deliveries (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    notification_id uuid NOT NULL REFERENCES notifications (id) ON DELETE CASCADE,
    workspace_id uuid NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    channel varchar(20) NOT NULL,
    provider varchar(40) NOT NULL,
    destination_key varchar(200) NOT NULL,
    recipient_email varchar(320) NULL,
    recipient_user_id uuid NULL REFERENCES users (id) ON DELETE SET NULL,
    template_code varchar(80) NOT NULL,
    template_version int NOT NULL,
    locale varchar(16) NOT NULL DEFAULT 'en',
    payload_ciphertext bytea NULL,
    payload_nonce bytea NULL,
    encryption_key_version varchar(50) NULL,
    status varchar(20) NOT NULL DEFAULT 'PENDING',
    claim_count int NOT NULL DEFAULT 0,
    delivery_attempt_count int NOT NULL DEFAULT 0,
    available_at timestamptz NOT NULL DEFAULT now(),
    locked_at timestamptz NULL,
    lease_until timestamptz NULL,
    claim_token uuid NULL,
    sent_at timestamptz NULL,
    last_error varchar(1000) NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_notification_delivery_destination UNIQUE (notification_id, channel, destination_key),
    CONSTRAINT ck_notification_delivery_channel CHECK (channel IN ('EMAIL', 'SYSTEM_ALERT')),
    CONSTRAINT ck_notification_delivery_provider CHECK (provider IN ('RESEND', 'SMTP', 'WEBHOOK')),
    CONSTRAINT ck_notification_delivery_template_version CHECK (template_version > 0),
    CONSTRAINT ck_notification_delivery_payload_nonce CHECK (payload_nonce IS NULL OR octet_length(payload_nonce) = 12),
    CONSTRAINT ck_notification_delivery_status CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'FAILED', 'CANCELLED', 'SUPPRESSED')),
    CONSTRAINT ck_notification_delivery_claim_count CHECK (claim_count >= 0),
    CONSTRAINT ck_notification_delivery_attempt_count CHECK (delivery_attempt_count >= 0),
    CONSTRAINT ck_notification_delivery_payload_state CHECK (
        (status IN ('PENDING', 'PROCESSING') AND payload_ciphertext IS NOT NULL
            AND octet_length(payload_ciphertext) > 0 AND payload_nonce IS NOT NULL)
        OR (status IN ('SENT', 'FAILED', 'CANCELLED', 'SUPPRESSED')
            AND payload_ciphertext IS NULL AND payload_nonce IS NULL)
    ),
    CONSTRAINT ck_notification_delivery_sent_at CHECK (
        (status = 'SENT' AND sent_at IS NOT NULL)
        OR (status <> 'SENT' AND sent_at IS NULL)
    )
);
CREATE INDEX ix_notification_deliveries_pending
    ON notification_deliveries (status, available_at)
    WHERE status = 'PENDING';
CREATE INDEX ix_notification_deliveries_processing
    ON notification_deliveries (status, lease_until)
    WHERE status = 'PROCESSING';
CREATE INDEX ix_notification_deliveries_ws_created ON notification_deliveries (workspace_id, created_at DESC);
CREATE INDEX ix_notification_deliveries_recipient_created ON notification_deliveries (recipient_user_id, created_at DESC);
CREATE INDEX ix_notification_deliveries_notification ON notification_deliveries (notification_id);

-- ---------- platform system alert channels (table created; internal alert API NOT enabled in Phase A) ----------
CREATE TABLE system_alert_channels (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name varchar(120) NOT NULL,
    channel_type varchar(20) NOT NULL,
    destination_ciphertext bytea NOT NULL,
    destination_nonce bytea NOT NULL,
    destination_key_version varchar(50) NOT NULL,
    destination_hint varchar(200) NOT NULL,
    secret_ciphertext bytea NULL,
    secret_nonce bytea NULL,
    secret_key_version varchar(50) NULL,
    min_severity varchar(20) NOT NULL DEFAULT 'WARNING',
    enabled boolean NOT NULL DEFAULT true,
    created_by uuid NULL REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_system_alert_channels_name UNIQUE (name),
    CONSTRAINT ck_system_alert_channels_type CHECK (channel_type IN ('EMAIL', 'WEBHOOK')),
    CONSTRAINT ck_system_alert_channels_destination CHECK (
        octet_length(destination_ciphertext) > 0 AND octet_length(destination_nonce) = 12
    ),
    CONSTRAINT ck_system_alert_channels_secret CHECK (
        (secret_ciphertext IS NULL AND secret_nonce IS NULL AND secret_key_version IS NULL)
        OR (secret_ciphertext IS NOT NULL AND secret_nonce IS NOT NULL
            AND secret_key_version IS NOT NULL AND octet_length(secret_nonce) = 12)
    ),
    CONSTRAINT ck_system_alert_channels_severity CHECK (min_severity IN ('INFO', 'WARNING', 'CRITICAL'))
);

-- ---------- seed templates (phase A: IN_APP + SYSTEM_ALERT templates; locale en) ----------
INSERT INTO notification_templates (
    id, code, channel, locale, version, category, severity, critical,
    subject, body, variables, status, published_at
)
VALUES
    (gen_random_uuid(), 'INVITATION_ACCEPTED', 'IN_APP', 'en', 1, 'WORKSPACE', 'INFO', false,
     'Workspace invitation accepted',
     'You have joined workspace {workspaceName}.',
     '["workspaceName"]'::jsonb, 'ACTIVE', now()),
    (gen_random_uuid(), 'USAGE_QUOTA_WARNING', 'IN_APP', 'en', 1, 'USAGE', 'WARNING', false,
     'Usage quota warning',
     'Workspace {workspaceName} has used {observed} of {limit} {metric} for period {period} ({threshold}% threshold).',
     '["workspaceName","observed","limit","metric","period","threshold"]'::jsonb, 'ACTIVE', now()),
    (gen_random_uuid(), 'USAGE_QUOTA_EXCEEDED', 'IN_APP', 'en', 1, 'USAGE', 'CRITICAL', true,
     'Usage quota exceeded',
     'Workspace {workspaceName} has reached {observed} of {limit} {metric} for period {period}.',
     '["workspaceName","observed","limit","metric","period"]'::jsonb, 'ACTIVE', now()),
    (gen_random_uuid(), 'SYSTEM_ALERT', 'SYSTEM_ALERT', 'en', 1, 'SYSTEM', 'WARNING', true,
     'System alert',
     '{message}',
     '["message"]'::jsonb, 'ACTIVE', now())
ON CONFLICT (code, channel, locale, version) DO NOTHING;

-- ---------- permissions: notifications:read / notifications:manage (OWNER, ADMIN, MEMBER) ----------
-- usage:read (OWNER/ADMIN only) is seeded by V35 together with usage_records.
INSERT INTO permissions (code, name, description)
VALUES
    ('notifications:read', 'Read Notifications',
     'View own in-app notifications'),
    ('notifications:manage', 'Manage Notifications',
     'Mark own notifications as read or archive them')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code IN ('OWNER', 'ADMIN', 'MEMBER')
  AND p.code IN ('notifications:read', 'notifications:manage')
ON CONFLICT DO NOTHING;
