-- ============================================================
-- V20: Tracking permissions (4.6; X-03: MEMBER is NOT granted sensitive tracking read)
-- tracking:read -> OWNER/ADMIN; tracking:manage -> OWNER/ADMIN
-- ============================================================

INSERT INTO permissions (code, name, description)
VALUES
    ('tracking:read', 'Read Tracking',
     'View conversions, attribution, Google Ads metrics, reconciliation and data quality'),
    ('tracking:manage', 'Manage Tracking',
     'Manage postback tokens, rematch conversions, trigger reconciliation and manage tracking configuration')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code IN ('OWNER', 'ADMIN')
  AND p.code IN ('tracking:read', 'tracking:manage')
ON CONFLICT DO NOTHING;
