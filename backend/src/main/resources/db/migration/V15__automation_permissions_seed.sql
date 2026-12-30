-- ============================================================
-- V15: Automation permissions (4.9 Phase 1; P1-04)
-- read: OWNER/ADMIN/MEMBER; manage/operate: OWNER/ADMIN (Phase 1 has no write endpoints;
-- manage/operate are reserved for Phase 3 workflows).
-- ============================================================

INSERT INTO permissions (code, name, description)
VALUES
    ('automation:read', 'Read Automation', 'View task runs and scheduled jobs'),
    ('automation:manage', 'Manage Automation', 'Manage automation definitions and schedules'),
    ('automation:operate', 'Operate Automation', 'Trigger, cancel, retry and approve automation runs')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code IN ('OWNER', 'ADMIN')
  AND p.code IN ('automation:read', 'automation:manage', 'automation:operate')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'MEMBER'
  AND p.code = 'automation:read'
ON CONFLICT DO NOTHING;
