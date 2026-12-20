-- Add owner-only permissions
INSERT INTO permissions (code, name, description)
VALUES
    (
        'workspace:delete',
        'Delete Workspace',
        'Delete or permanently close a workspace'
    ),
    (
        'workspace:transfer_ownership',
        'Transfer Workspace Ownership',
        'Transfer workspace ownership to another member'
    );

-- Only OWNER receives these permissions
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'OWNER'
AND p.code IN (
    'workspace:delete',
    'workspace:transfer_ownership'
);
