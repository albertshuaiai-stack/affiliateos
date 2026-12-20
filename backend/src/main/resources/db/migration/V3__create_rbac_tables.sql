CREATE TABLE workspace_memberships (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    workspace_id UUID NOT NULL REFERENCES workspaces(id),
    user_id UUID NOT NULL REFERENCES users(id),

    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',

    joined_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_workspace_membership
        UNIQUE (workspace_id, user_id),

    CONSTRAINT ck_membership_status
        CHECK (
            status IN ('INVITED', 'ACTIVE', 'SUSPENDED', 'REMOVED')
        )
);

CREATE INDEX idx_memberships_user
    ON workspace_memberships(user_id);

CREATE INDEX idx_memberships_workspace
    ON workspace_memberships(workspace_id);

CREATE TABLE roles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    code VARCHAR(50) NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL,
    description TEXT,

    is_system BOOLEAN NOT NULL DEFAULT FALSE,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE permissions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    code VARCHAR(100) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    description TEXT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE membership_roles (
    membership_id UUID NOT NULL
        REFERENCES workspace_memberships(id) ON DELETE CASCADE,

    role_id UUID NOT NULL
        REFERENCES roles(id),

    assigned_by UUID REFERENCES users(id) ON DELETE SET NULL,

    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    PRIMARY KEY (membership_id, role_id)
);

CREATE INDEX idx_membership_roles_role
    ON membership_roles(role_id);

CREATE TABLE role_permissions (
    role_id UUID NOT NULL
        REFERENCES roles(id) ON DELETE CASCADE,

    permission_id UUID NOT NULL
        REFERENCES permissions(id) ON DELETE CASCADE,

    PRIMARY KEY (role_id, permission_id)
);

-- Built-in workspace roles
INSERT INTO roles (code, name, description, is_system)
VALUES
    ('OWNER', 'Workspace Owner', 'Full workspace ownership', TRUE),
    ('ADMIN', 'Workspace Administrator', 'Workspace administration', TRUE),
    ('MEMBER', 'Workspace Member', 'Standard workspace member', TRUE);

-- Initial permission catalog
INSERT INTO permissions (code, name, description)
VALUES
    ('workspace:read', 'Read Workspace', 'View workspace information'),
    ('workspace:update', 'Update Workspace', 'Update workspace settings'),
    ('members:read', 'Read Members', 'View workspace members'),
    ('members:invite', 'Invite Members', 'Invite new members'),
    ('members:manage', 'Manage Members', 'Manage member status'),
    ('roles:read', 'Read Roles', 'View roles and permissions'),
    ('roles:manage', 'Manage Roles', 'Manage role assignments'),
    ('profile:read', 'Read Profile', 'View user profile'),
    ('profile:update', 'Update Profile', 'Update user profile'),
    ('audit:read', 'Read Audit Logs', 'View workspace audit logs');

-- OWNER receives all initial permissions
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'OWNER';

-- ADMIN receives operational permissions
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'ADMIN'
AND p.code IN (
    'workspace:read',
    'workspace:update',
    'members:read',
    'members:invite',
    'members:manage',
    'roles:read',
    'roles:manage',
    'profile:read',
    'profile:update',
    'audit:read'
);

-- MEMBER receives standard permissions
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'MEMBER'
AND p.code IN (
    'workspace:read',
    'members:read',
    'roles:read',
    'profile:read',
    'profile:update'
);
