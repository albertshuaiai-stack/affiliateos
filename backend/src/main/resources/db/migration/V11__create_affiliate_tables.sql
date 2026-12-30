-- ============================================================
-- V11: Affiliate network management foundation (4.3.1)
-- Tables: affiliate_networks, network_accounts, network_account_credentials,
--         programs, offers, commission_rules, commission_rule_tiers
-- Notes: affiliate_networks is a global catalog (no workspace_id).
--        Tenant tables carry workspace_id and composite FKs (tenant isolation).
-- ============================================================

CREATE TABLE affiliate_networks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    code VARCHAR(60) NOT NULL,
    name VARCHAR(160) NOT NULL,
    website_url VARCHAR(2048),
    default_currency CHAR(3),

    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_affiliate_networks_code UNIQUE (code),
    CONSTRAINT ck_affiliate_networks_code
        CHECK (code ~ '^[a-z0-9][a-z0-9_-]*$'),
    CONSTRAINT ck_affiliate_networks_name
        CHECK (length(trim(name)) > 0),
    CONSTRAINT ck_affiliate_networks_website_url
        CHECK (website_url IS NULL OR website_url ~* '^https?://'),
    CONSTRAINT ck_affiliate_networks_default_currency
        CHECK (default_currency IS NULL OR default_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_affiliate_networks_status
        CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE INDEX idx_affiliate_networks_status
    ON affiliate_networks(status);

CREATE TABLE network_accounts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    workspace_id UUID NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    network_id UUID NOT NULL REFERENCES affiliate_networks(id),

    label VARCHAR(120) NOT NULL,
    external_account_id VARCHAR(255),

    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    sync_status VARCHAR(20) NOT NULL DEFAULT 'NEVER_SYNCED',

    mapping_version VARCHAR(50),
    last_cursor TEXT,
    last_sync_at TIMESTAMPTZ,
    last_success_at TIMESTAMPTZ,
    last_error VARCHAR(500),

    adapter_code VARCHAR(60),
    adapter_version VARCHAR(20),

    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_network_accounts_label
        UNIQUE (workspace_id, network_id, label),
    CONSTRAINT uk_network_accounts_id_workspace
        UNIQUE (id, workspace_id),
    CONSTRAINT ck_network_accounts_label
        CHECK (length(trim(label)) > 0),
    CONSTRAINT ck_network_accounts_external_account_id
        CHECK (external_account_id IS NULL OR length(trim(external_account_id)) > 0),
    CONSTRAINT ck_network_accounts_status
        CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_network_accounts_sync_status
        CHECK (sync_status IN ('NEVER_SYNCED', 'SYNCING', 'OK', 'FAILED')),
    CONSTRAINT ck_network_accounts_adapter_code
        CHECK (adapter_code IS NULL OR length(trim(adapter_code)) > 0),
    CONSTRAINT ck_network_accounts_adapter_version
        CHECK (adapter_version IS NULL OR length(trim(adapter_version)) > 0)
);

CREATE UNIQUE INDEX uk_network_accounts_external
    ON network_accounts(workspace_id, network_id, external_account_id)
    WHERE external_account_id IS NOT NULL;

CREATE INDEX idx_network_accounts_ws
    ON network_accounts(workspace_id, status);

CREATE INDEX idx_network_accounts_network
    ON network_accounts(network_id);

CREATE TABLE network_account_credentials (
    account_id UUID PRIMARY KEY REFERENCES network_accounts(id) ON DELETE CASCADE,

    credential_version INT NOT NULL DEFAULT 1,
    credential_schema_version INT NOT NULL DEFAULT 1,

    payload_ciphertext BYTEA NOT NULL,
    payload_nonce BYTEA NOT NULL,
    key_version VARCHAR(50) NOT NULL,

    updated_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_network_account_credentials_version
        CHECK (credential_version >= 1),
    CONSTRAINT ck_network_account_credentials_schema_version
        CHECK (credential_schema_version >= 1),
    CONSTRAINT ck_network_account_credentials_ciphertext
        CHECK (octet_length(payload_ciphertext) > 0),
    CONSTRAINT ck_network_account_credentials_nonce
        CHECK (octet_length(payload_nonce) = 12),
    CONSTRAINT ck_network_account_credentials_key_version
        CHECK (length(trim(key_version)) > 0)
);

CREATE TABLE programs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    workspace_id UUID NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    network_account_id UUID NOT NULL,

    external_program_id VARCHAR(255),
    name VARCHAR(200) NOT NULL,
    advertiser_name VARCHAR(200),
    program_url VARCHAR(2048),

    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    source VARCHAR(20) NOT NULL DEFAULT 'MANUAL',
    last_synced_at TIMESTAMPTZ,

    platform_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    platform_schema_version VARCHAR(20) NOT NULL DEFAULT '1',

    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_programs_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_programs_account_workspace
        FOREIGN KEY (network_account_id, workspace_id)
        REFERENCES network_accounts(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_programs_name CHECK (length(trim(name)) > 0),
    CONSTRAINT ck_programs_status
        CHECK (status IN ('ACTIVE', 'PAUSED', 'ENDED', 'ARCHIVED')),
    CONSTRAINT ck_programs_source CHECK (source IN ('MANUAL', 'API_SYNC')),
    CONSTRAINT ck_programs_program_url
        CHECK (program_url IS NULL OR program_url ~* '^https?://'),
    CONSTRAINT ck_programs_platform_payload
        CHECK (jsonb_typeof(platform_payload) = 'object'),
    CONSTRAINT ck_programs_platform_schema_version
        CHECK (length(trim(platform_schema_version)) > 0)
);

CREATE UNIQUE INDEX uk_programs_external
    ON programs(workspace_id, network_account_id, external_program_id)
    WHERE external_program_id IS NOT NULL;

CREATE INDEX idx_programs_account_status
    ON programs(workspace_id, network_account_id, status);

CREATE INDEX idx_programs_ws_name
    ON programs(workspace_id, name);

CREATE TABLE offers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    workspace_id UUID NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL,

    external_offer_id VARCHAR(255),
    name VARCHAR(200) NOT NULL,
    description TEXT,

    landing_url VARCHAR(2048) NOT NULL,
    tracking_url VARCHAR(2048) NOT NULL,
    terms_url VARCHAR(2048),

    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    countries JSONB NOT NULL DEFAULT '[]'::jsonb,
    category VARCHAR(80),
    currency CHAR(3),
    source VARCHAR(20) NOT NULL DEFAULT 'MANUAL',
    last_synced_at TIMESTAMPTZ,

    platform_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    platform_schema_version VARCHAR(20),

    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_offers_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_offers_program_workspace
        FOREIGN KEY (program_id, workspace_id)
        REFERENCES programs(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_offers_name CHECK (length(trim(name)) > 0),
    CONSTRAINT ck_offers_description
        CHECK (description IS NULL OR length(description) <= 4000),
    CONSTRAINT ck_offers_landing_url CHECK (landing_url ~* '^https?://'),
    CONSTRAINT ck_offers_tracking_url CHECK (tracking_url ~* '^https?://'),
    CONSTRAINT ck_offers_terms_url
        CHECK (terms_url IS NULL OR terms_url ~* '^https?://'),
    CONSTRAINT ck_offers_status
        CHECK (status IN ('ACTIVE', 'PAUSED', 'EXPIRED', 'ARCHIVED')),
    CONSTRAINT ck_offers_countries
        CHECK (jsonb_typeof(countries) = 'array' AND jsonb_array_length(countries) <= 50),
    CONSTRAINT ck_offers_currency
        CHECK (currency IS NULL OR currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_offers_source CHECK (source IN ('MANUAL', 'API_SYNC')),
    CONSTRAINT ck_offers_platform_payload
        CHECK (jsonb_typeof(platform_payload) = 'object'),
    CONSTRAINT ck_offers_platform_schema_version
        CHECK (platform_schema_version IS NULL OR length(trim(platform_schema_version)) > 0)
);

CREATE UNIQUE INDEX uk_offers_external
    ON offers(workspace_id, program_id, external_offer_id)
    WHERE external_offer_id IS NOT NULL;

CREATE INDEX idx_offers_program_status
    ON offers(workspace_id, program_id, status);

CREATE INDEX idx_offers_ws_status
    ON offers(workspace_id, status);

CREATE TABLE commission_rules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    workspace_id UUID NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    offer_id UUID NOT NULL,

    rule_type VARCHAR(30) NOT NULL,
    rate NUMERIC(9,6),
    currency CHAR(3) NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,

    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    source VARCHAR(20) NOT NULL DEFAULT 'MANUAL',
    external_rule_id VARCHAR(255),
    version INT NOT NULL DEFAULT 1,

    platform_payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    platform_schema_version VARCHAR(20),

    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_commission_rules_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_commission_rules_offer_workspace
        FOREIGN KEY (offer_id, workspace_id)
        REFERENCES offers(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_commission_rules_type
        CHECK (rule_type IN ('PERCENTAGE', 'FIXED_AMOUNT', 'TIERED_PERCENTAGE')),
    CONSTRAINT ck_commission_rules_rate
        CHECK (
            (rule_type = 'PERCENTAGE' AND rate IS NOT NULL AND rate > 0 AND rate <= 100)
            OR
            (rule_type = 'FIXED_AMOUNT' AND rate IS NOT NULL AND rate > 0)
            OR
            (rule_type = 'TIERED_PERCENTAGE' AND rate IS NULL)
        ),
    CONSTRAINT ck_commission_rules_currency
        CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_commission_rules_effective_period
        CHECK (effective_to IS NULL OR effective_to >= effective_from),
    CONSTRAINT ck_commission_rules_status
        CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_commission_rules_source CHECK (source IN ('MANUAL', 'API_SYNC')),
    CONSTRAINT ck_commission_rules_version CHECK (version >= 1),
    CONSTRAINT ck_commission_rules_platform_payload
        CHECK (jsonb_typeof(platform_payload) = 'object'),
    CONSTRAINT ck_commission_rules_platform_schema_version
        CHECK (platform_schema_version IS NULL OR length(trim(platform_schema_version)) > 0)
);

CREATE UNIQUE INDEX uk_commission_rules_external
    ON commission_rules(workspace_id, offer_id, external_rule_id)
    WHERE external_rule_id IS NOT NULL;

CREATE INDEX idx_commission_rules_offer_status_from
    ON commission_rules(workspace_id, offer_id, status, effective_from);

CREATE TABLE commission_rule_tiers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    workspace_id UUID NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    rule_id UUID NOT NULL,

    tier_order INT NOT NULL,
    from_amount NUMERIC(18,6) NOT NULL,
    to_amount NUMERIC(18,6),
    rate NUMERIC(9,6) NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_commission_rule_tiers_order UNIQUE (rule_id, tier_order),
    CONSTRAINT fk_commission_rule_tiers_rule_workspace
        FOREIGN KEY (rule_id, workspace_id)
        REFERENCES commission_rules(id, workspace_id) ON DELETE CASCADE,
    CONSTRAINT ck_commission_rule_tiers_order CHECK (tier_order >= 0),
    CONSTRAINT ck_commission_rule_tiers_from CHECK (from_amount >= 0),
    CONSTRAINT ck_commission_rule_tiers_to
        CHECK (to_amount IS NULL OR to_amount > from_amount),
    CONSTRAINT ck_commission_rule_tiers_rate CHECK (rate > 0 AND rate <= 100)
);

CREATE INDEX idx_commission_rule_tiers_rule
    ON commission_rule_tiers(rule_id);
