-- ============================================================
-- V53: Commission permissions (4.7; X-03)
-- commission:read -> OWNER/ADMIN; commission:manage -> OWNER/ADMIN; commission:settle -> OWNER only
-- ============================================================

INSERT INTO permissions (code, name, description)
VALUES
    ('commission:read', 'Read Commissions',
     'View commission observations, ledger, facts, adjustments, settlements, payouts and reconciliation'),
    ('commission:manage', 'Manage Commissions',
     'Request commission adjustments, rebuild projections and manage commission configuration'),
    ('commission:settle', 'Settle Commissions',
     'Approve/reject adjustments (four-eyes), open/close/void settlements and record/void payouts')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code IN ('OWNER', 'ADMIN')
  AND p.code IN ('commission:read', 'commission:manage')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'OWNER'
  AND p.code = 'commission:settle'
ON CONFLICT DO NOTHING;
