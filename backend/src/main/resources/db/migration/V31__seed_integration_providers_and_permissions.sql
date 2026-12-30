-- ============================================================
-- V31: Integration Hub (4.11) provider seed + permissions (X-03)
-- integration:read -> OWNER/ADMIN/MEMBER
-- integration:manage -> OWNER/ADMIN
-- integration:credentials_manage -> OWNER only
-- Phase 1 first provider: google_ads (skeleton: no OAuth flow, no real pull yet).
-- ============================================================

INSERT INTO permissions (code, name, description)
VALUES
    ('integration:read', 'Read Integrations',
     'View integration providers, connections, sync runs and webhook endpoints (never secrets)'),
    ('integration:manage', 'Manage Integrations',
     'Create and update integration connections, run connection tests, trigger and inspect sync runs'),
    ('integration:credentials_manage', 'Manage Integration Credentials',
     'Set, rotate or revoke third-party integration credentials')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'OWNER'
  AND p.code IN ('integration:read', 'integration:manage', 'integration:credentials_manage')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'ADMIN'
  AND p.code IN ('integration:read', 'integration:manage')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'MEMBER'
  AND p.code IN ('integration:read')
ON CONFLICT DO NOTHING;

-- Phase 1 first provider: google_ads (skeleton adapter; OAuth flow and real pull
-- are enabled in a later phase; Google Ads data in Phase A flows through 4.4 push).
-- P2-2: capabilities.sync is false in Phase 1 because the adapter's sync reports
-- UNSUPPORTED until the real pull is enabled; manual POST .../sync still records a
-- FAILED UNSUPPORTED run for diagnostics. OAuth/webhook tables stay empty in Phase 1.
INSERT INTO integration_providers (
    id, code, name, kind, status, auth_types, capabilities,
    rate_limit_per_minute, rate_limit_per_day,
    max_retry_attempts, base_backoff_seconds, max_backoff_seconds,
    connect_timeout_ms, read_timeout_ms, webhook_signature_scheme
)
VALUES (
    gen_random_uuid(), 'google_ads', 'Google Ads', 'AD_PLATFORM', 'ACTIVE',
    '["OAUTH2"]'::jsonb,
    '{"sync": false, "testConnection": true, "webhook": false, "publish": false}'::jsonb,
    60, NULL,
    3, 1, 60,
    5000, 15000, 'NONE'
)
ON CONFLICT (code) DO NOTHING;
