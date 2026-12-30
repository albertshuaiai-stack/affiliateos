-- ============================================================
-- V12: Affiliate permissions + Phase A platform seed (BonusArrive only)
-- ============================================================

INSERT INTO permissions (code, name, description)
VALUES
    ('affiliate:read', 'Read Affiliate Networks',
     'View affiliate networks, accounts, programs, offers and commission rules'),
    ('affiliate:manage', 'Manage Affiliate Networks',
     'Create and update affiliate accounts, programs, offers and commission rules'),
    ('affiliate:credentials_manage', 'Manage Affiliate Credentials',
     'Set or delete affiliate network account credentials')
ON CONFLICT (code) DO NOTHING;

-- OWNER receives all three affiliate permissions
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'OWNER'
  AND p.code IN ('affiliate:read', 'affiliate:manage', 'affiliate:credentials_manage')
ON CONFLICT DO NOTHING;

-- ADMIN receives read + manage (credentials remain OWNER-only)
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'ADMIN'
  AND p.code IN ('affiliate:read', 'affiliate:manage')
ON CONFLICT DO NOTHING;

-- MEMBER receives read only
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'MEMBER'
  AND p.code IN ('affiliate:read')
ON CONFLICT DO NOTHING;

-- Phase A platform seed: BonusArrive only (other networks are added when their
-- adapters are implemented; users cannot create networks).
INSERT INTO affiliate_networks (id, code, name, website_url, default_currency, status)
VALUES (gen_random_uuid(), 'bonusarrive', 'BonusArrive', 'https://www.bonusarrive.com', 'USD', 'ACTIVE')
ON CONFLICT (code) DO NOTHING;
