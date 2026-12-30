-- ============================================================
-- V48: Analytics & Reporting (4.10) permissions (X-03).
-- analytics:read / analytics:export / analytics:manage -> OWNER, ADMIN only.
-- MEMBER deliberately gets none (financial-sensitive reads: analytics:read
-- is OWNER/ADMIN only; see 4.10 design §6.1 / X-03).
-- ============================================================

INSERT INTO permissions (code, name, description)
VALUES
    ('analytics:read', 'Read Analytics',
     'View analytics metrics, data freshness, reporting settings and refresh runs'),
    ('analytics:export', 'Export Analytics',
     'Create, view and download analytics CSV exports'),
    ('analytics:manage', 'Manage Analytics',
     'Trigger analytics refreshes and backfills, manage anomalies and reporting settings')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code IN ('OWNER', 'ADMIN')
  AND p.code IN ('analytics:read', 'analytics:export', 'analytics:manage')
ON CONFLICT DO NOTHING;
