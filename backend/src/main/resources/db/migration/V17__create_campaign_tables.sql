-- ============================================================
-- V17: Campaign / Ads execution core (4.4 Phase A, design §15 channel-agnostic model)
-- traffic_sources + traffic_source_accounts + campaigns + campaign_offers + ad_groups + ads
-- + campaign_ad_mappings + placements + tracking_links + campaign_tags + launch_tasks + launch_task_results
-- ============================================================

CREATE TABLE traffic_sources (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code varchar(40) NOT NULL,
    name varchar(80) NOT NULL,
    type varchar(20) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_traffic_sources_code UNIQUE (code),
    CONSTRAINT ck_traffic_sources_type CHECK (type IN ('SEARCH', 'DISPLAY', 'SOCIAL', 'EMAIL', 'ORGANIC', 'OTHER')),
    CONSTRAINT ck_traffic_sources_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

INSERT INTO traffic_sources (code, name, type) VALUES
    ('GOOGLE_ADS', 'Google Ads', 'SEARCH'),
    ('BING_ADS', 'Bing Ads', 'SEARCH'),
    ('META', 'Meta Ads', 'SOCIAL'),
    ('TIKTOK', 'TikTok Ads', 'SOCIAL'),
    ('PINTEREST', 'Pinterest Ads', 'SOCIAL'),
    ('EMAIL', 'Email', 'EMAIL'),
    ('ORGANIC', 'Organic', 'ORGANIC'),
    ('OTHER', 'Other', 'OTHER')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE traffic_source_accounts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    traffic_source varchar(40) NOT NULL REFERENCES traffic_sources(code),
    external_account_id varchar(64) NOT NULL,
    name varchar(120) NOT NULL,
    currency char(3) NOT NULL,
    timezone varchar(64) NOT NULL,
    integration_connection_id uuid NULL,
    push_token_hash char(64) NULL,
    token_version int NOT NULL DEFAULT 1,
    ads_push_enabled boolean NOT NULL DEFAULT true,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    last_push_at timestamptz NULL,
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_traffic_source_accounts_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_traffic_source_accounts_account UNIQUE (workspace_id, traffic_source, external_account_id),
    CONSTRAINT ck_tsa_account CHECK (
        (traffic_source = 'GOOGLE_ADS' AND external_account_id ~ '^[0-9]{4,33}$')
        OR (traffic_source <> 'GOOGLE_ADS' AND external_account_id ~ '^[A-Za-z0-9_-]{4,64}$')
    ),
    CONSTRAINT ck_tsa_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_tsa_timezone CHECK (length(trim(timezone)) > 0),
    CONSTRAINT ck_tsa_name CHECK (length(trim(name)) > 0),
    CONSTRAINT ck_tsa_status CHECK (status IN ('ACTIVE', 'REVOKED')),
    CONSTRAINT ck_tsa_token_version CHECK (token_version >= 1)
);

CREATE UNIQUE INDEX uk_traffic_source_accounts_token ON traffic_source_accounts (push_token_hash)
    WHERE push_token_hash IS NOT NULL;
CREATE INDEX ix_tsa_workspace_status ON traffic_source_accounts (workspace_id, status);

CREATE TABLE campaigns (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    traffic_source_id uuid NOT NULL REFERENCES traffic_sources(id),
    offer_id uuid NOT NULL,
    content_asset_id uuid NULL,
    name varchar(160) NOT NULL,
    code varchar(60) NOT NULL,
    description text NULL,
    status varchar(20) NOT NULL DEFAULT 'DRAFT',
    country char(2) NOT NULL,
    language varchar(10) NULL,
    daily_budget numeric(18,6) NULL,
    budget_currency char(3) NULL,
    target_type varchar(20) NOT NULL DEFAULT 'NONE',
    target_value numeric(18,6) NULL,
    start_date date NULL,
    end_date date NULL,
    auto_tagging boolean NOT NULL DEFAULT true,
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_campaigns_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_campaigns_ws_code UNIQUE (workspace_id, code),
    CONSTRAINT fk_campaigns_offer_workspace
        FOREIGN KEY (offer_id, workspace_id) REFERENCES offers(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_campaigns_code CHECK (code ~ '^[a-z0-9][a-z0-9_-]*$'),
    CONSTRAINT ck_campaigns_name CHECK (length(trim(name)) > 0),
    CONSTRAINT ck_campaigns_status CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'COMPLETED', 'ARCHIVED')),
    CONSTRAINT ck_campaigns_country CHECK (country ~ '^[A-Z]{2}$'),
    CONSTRAINT ck_campaigns_budget CHECK (daily_budget IS NULL OR daily_budget >= 0),
    CONSTRAINT ck_campaigns_budget_currency CHECK (budget_currency IS NULL OR budget_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_campaigns_target_type CHECK (target_type IN ('ROAS', 'CPA', 'EPC', 'REVENUE', 'CONVERSIONS', 'NONE')),
    CONSTRAINT ck_campaigns_target_value CHECK (target_value IS NULL OR target_value >= 0),
    CONSTRAINT ck_campaigns_dates CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date),
    CONSTRAINT ck_campaigns_description CHECK (description IS NULL OR length(description) <= 2000)
);

CREATE INDEX ix_campaigns_ws_status ON campaigns (workspace_id, status);
CREATE INDEX ix_campaigns_ws_offer ON campaigns (workspace_id, offer_id);
CREATE INDEX ix_campaigns_ws_source ON campaigns (workspace_id, traffic_source_id);

CREATE TABLE campaign_offers (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    campaign_id uuid NOT NULL,
    offer_id uuid NOT NULL,
    role varchar(20) NOT NULL DEFAULT 'PRIMARY',
    country char(2) NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_campaign_offers_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_campaign_offers_ws_campaign_offer UNIQUE (workspace_id, campaign_id, offer_id),
    CONSTRAINT fk_campaign_offers_campaign_workspace
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_campaign_offers_offer_workspace
        FOREIGN KEY (offer_id, workspace_id) REFERENCES offers(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_campaign_offers_role CHECK (role IN ('PRIMARY', 'SECONDARY')),
    CONSTRAINT ck_campaign_offers_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_campaign_offers_country CHECK (country IS NULL OR country ~ '^[A-Z]{2}$')
);

CREATE UNIQUE INDEX uk_campaign_offers_primary ON campaign_offers (workspace_id, campaign_id)
    WHERE role = 'PRIMARY' AND status = 'ACTIVE';
CREATE INDEX ix_campaign_offers_ws_offer ON campaign_offers (workspace_id, offer_id);

CREATE TABLE ad_groups (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    campaign_id uuid NOT NULL,
    name varchar(160) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'DRAFT',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_ad_groups_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_ad_groups_campaign_name UNIQUE (campaign_id, name),
    CONSTRAINT fk_ad_groups_campaign_workspace
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_ad_groups_name CHECK (length(trim(name)) > 0),
    CONSTRAINT ck_ad_groups_status CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'ARCHIVED'))
);

CREATE INDEX ix_ad_groups_campaign_status ON ad_groups (campaign_id, status);

CREATE TABLE ads (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    campaign_id uuid NOT NULL,
    adgroup_id uuid NOT NULL,
    name varchar(160) NOT NULL,
    content_asset_id uuid NULL,
    status varchar(20) NOT NULL DEFAULT 'DRAFT',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_ads_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_ads_adgroup_name UNIQUE (adgroup_id, name),
    CONSTRAINT fk_ads_campaign_workspace
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_ads_adgroup_workspace
        FOREIGN KEY (adgroup_id, workspace_id) REFERENCES ad_groups(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_ads_name CHECK (length(trim(name)) > 0),
    CONSTRAINT ck_ads_status CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'ARCHIVED'))
);

CREATE INDEX ix_ads_ws_campaign ON ads (workspace_id, campaign_id);

CREATE TABLE campaign_ad_mappings (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    traffic_source varchar(40) NOT NULL REFERENCES traffic_sources(code),
    external_account_id varchar(64) NOT NULL,
    external_campaign_id varchar(64) NOT NULL,
    external_adgroup_id varchar(64) NOT NULL DEFAULT '',
    external_ad_id varchar(64) NOT NULL DEFAULT '',
    campaign_id uuid NOT NULL,
    adgroup_id uuid NULL,
    ad_id uuid NULL,
    offer_id uuid NOT NULL,
    country char(2) NOT NULL,
    external_status varchar(30) NULL,
    external_status_at timestamptz NULL,
    last_synced_at timestamptz NULL,
    mapping_status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_campaign_ad_mappings_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_campaign_ad_mappings_external UNIQUE (
        workspace_id, traffic_source, external_account_id,
        external_campaign_id, external_adgroup_id, external_ad_id
    ),
    CONSTRAINT fk_campaign_ad_mappings_campaign_workspace
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_campaign_ad_mappings_adgroup_workspace
        FOREIGN KEY (adgroup_id, workspace_id) REFERENCES ad_groups(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_campaign_ad_mappings_ad_workspace
        FOREIGN KEY (ad_id, workspace_id) REFERENCES ads(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_campaign_ad_mappings_offer_workspace
        FOREIGN KEY (offer_id, workspace_id) REFERENCES offers(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_campaign_ad_mappings_adgroup CHECK (
        (external_adgroup_id = '' AND adgroup_id IS NULL)
        OR (external_adgroup_id <> '' AND adgroup_id IS NOT NULL)
    ),
    CONSTRAINT ck_campaign_ad_mappings_ad CHECK (
        (external_ad_id = '' AND ad_id IS NULL)
        OR (external_ad_id <> '' AND ad_id IS NOT NULL)
    ),
    CONSTRAINT ck_campaign_ad_mappings_status CHECK (mapping_status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT ck_campaign_ad_mappings_country CHECK (country ~ '^[A-Z]{2}$'),
    CONSTRAINT ck_campaign_ad_mappings_external_ids CHECK (
        external_account_id ~ '^[A-Za-z0-9_-]{4,64}$'
        AND external_campaign_id ~ '^[A-Za-z0-9_-]{1,64}$'
        AND (external_adgroup_id = '' OR external_adgroup_id ~ '^[A-Za-z0-9_-]{1,64}$')
        AND (external_ad_id = '' OR external_ad_id ~ '^[A-Za-z0-9_-]{1,64}$')
    )
);

CREATE INDEX ix_mappings_resolution ON campaign_ad_mappings (
    workspace_id, traffic_source, external_account_id, external_campaign_id, external_adgroup_id
);
CREATE INDEX ix_mappings_ws_campaign ON campaign_ad_mappings (workspace_id, campaign_id);

CREATE TABLE placements (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    campaign_id uuid NOT NULL,
    source_id uuid NOT NULL REFERENCES traffic_sources(id),
    name varchar(160) NOT NULL,
    placement_type varchar(20) NOT NULL,
    external_placement_id varchar(255) NULL,
    country char(2) NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_placements_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_placements_campaign_name UNIQUE (campaign_id, name),
    CONSTRAINT fk_placements_campaign_workspace
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_placements_type CHECK (placement_type IN ('SEARCH', 'DISPLAY', 'SOCIAL', 'FEED', 'EMAIL', 'OTHER')),
    CONSTRAINT ck_placements_status CHECK (status IN ('ACTIVE', 'PAUSED', 'ARCHIVED')),
    CONSTRAINT ck_placements_country CHECK (country IS NULL OR country ~ '^[A-Z]{2}$'),
    CONSTRAINT ck_placements_name CHECK (length(trim(name)) > 0)
);

CREATE INDEX ix_placements_ws_campaign ON placements (workspace_id, campaign_id);

CREATE TABLE tracking_links (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    campaign_id uuid NOT NULL,
    offer_id uuid NULL,
    placement_id uuid NULL,
    traffic_source_id uuid NULL REFERENCES traffic_sources(id),
    destination_url varchar(2048) NOT NULL,
    utm_source varchar(200) NULL,
    utm_medium varchar(200) NULL,
    utm_campaign varchar(200) NULL,
    utm_content varchar(200) NULL,
    utm_term varchar(200) NULL,
    short_code varchar(16) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_tracking_links_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_tracking_links_short_code UNIQUE (short_code),
    CONSTRAINT fk_tracking_links_campaign_workspace
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_tracking_links_offer_workspace
        FOREIGN KEY (offer_id, workspace_id) REFERENCES offers(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_tracking_links_placement_workspace
        FOREIGN KEY (placement_id, workspace_id) REFERENCES placements(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_tracking_links_destination CHECK (destination_url ~* '^https?://' AND length(destination_url) <= 2048),
    CONSTRAINT ck_tracking_links_short_code CHECK (short_code ~ '^[A-Za-z0-9_-]{4,16}$'),
    CONSTRAINT ck_tracking_links_status CHECK (status IN ('ACTIVE', 'DISABLED', 'ARCHIVED'))
);

CREATE INDEX ix_tracking_links_ws_campaign ON tracking_links (workspace_id, campaign_id);

CREATE TABLE campaign_tags (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    campaign_id uuid NOT NULL,
    tag varchar(40) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_campaign_tags_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_campaign_tags_campaign_tag UNIQUE (campaign_id, tag),
    CONSTRAINT fk_campaign_tags_campaign_workspace
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_campaign_tags_tag CHECK (tag ~ '^[a-z0-9_-]{1,40}$')
);

CREATE INDEX ix_campaign_tags_ws_tag ON campaign_tags (workspace_id, tag);

CREATE TABLE launch_tasks (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    campaign_id uuid NOT NULL,
    ad_group_id uuid NULL,
    ad_id uuid NULL,
    traffic_source varchar(40) NOT NULL REFERENCES traffic_sources(code),
    traffic_source_account_id uuid NULL,
    action varchar(30) NOT NULL,
    payload jsonb NOT NULL DEFAULT '{}'::jsonb,
    payload_digest char(64) NOT NULL,
    decision_id uuid NULL,
    approval_id uuid NULL,
    status varchar(20) NOT NULL DEFAULT 'QUEUED',
    attempt int NOT NULL DEFAULT 0,
    lease_until timestamptz NULL,
    claim_token varchar(80) NULL,
    error_category varchar(30) NULL,
    error_code varchar(60) NULL,
    error_summary varchar(500) NULL,
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    started_at timestamptz NULL,
    finished_at timestamptz NULL,
    CONSTRAINT uk_launch_tasks_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_launch_tasks_campaign_workspace
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_launch_tasks_adgroup_workspace
        FOREIGN KEY (ad_group_id, workspace_id) REFERENCES ad_groups(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_launch_tasks_ad_workspace
        FOREIGN KEY (ad_id, workspace_id) REFERENCES ads(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_launch_tasks_account_workspace
        FOREIGN KEY (traffic_source_account_id, workspace_id)
        REFERENCES traffic_source_accounts(id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_launch_tasks_action CHECK (action IN (
        'CREATE_CAMPAIGN', 'CREATE_AD_GROUP', 'CREATE_AD', 'UPDATE_BUDGET', 'UPDATE_TEMPLATE',
        'UPDATE_FINAL_URL', 'PAUSE', 'RESUME', 'ARCHIVE', 'UPDATE_NAME', 'UPDATE_TARGET'
    )),
    CONSTRAINT ck_launch_tasks_status CHECK (status IN (
        'QUEUED', 'CLAIMED', 'EXECUTING', 'SUCCEEDED', 'FAILED', 'DEAD', 'CANCELLED'
    )),
    CONSTRAINT ck_launch_tasks_digest CHECK (payload_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_launch_tasks_attempt CHECK (attempt >= 0)
);

CREATE UNIQUE INDEX uk_launch_tasks_inflight ON launch_tasks (workspace_id, campaign_id, action, payload_digest)
    WHERE status IN ('QUEUED', 'CLAIMED', 'EXECUTING');
CREATE INDEX ix_launch_tasks_ws_status ON launch_tasks (workspace_id, status);
CREATE INDEX ix_launch_tasks_campaign_created ON launch_tasks (campaign_id, created_at);

CREATE TABLE launch_task_results (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    task_id uuid NOT NULL,
    external_account_id varchar(64) NULL,
    external_campaign_id varchar(64) NULL,
    external_adgroup_ids jsonb NOT NULL DEFAULT '[]'::jsonb,
    external_ad_ids jsonb NOT NULL DEFAULT '[]'::jsonb,
    final_url varchar(2048) NULL,
    tracking_template varchar(2048) NULL,
    request_summary jsonb NULL,
    response_summary jsonb NULL,
    http_status int NULL,
    error_category varchar(30) NULL,
    error_code varchar(60) NULL,
    raw_hash char(64) NULL,
    started_at timestamptz NULL,
    finished_at timestamptz NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_launch_task_results_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_launch_task_results_task UNIQUE (workspace_id, task_id),
    CONSTRAINT fk_launch_task_results_task_workspace
        FOREIGN KEY (task_id, workspace_id) REFERENCES launch_tasks(id, workspace_id) ON DELETE RESTRICT
);

CREATE INDEX ix_launch_task_results_ws_task ON launch_task_results (workspace_id, task_id);

-- ============================================================
-- V18: Campaign permissions (4.4; X-03 total 31 permissions unchanged)
-- campaigns:read: OWNER/ADMIN/MEMBER; campaigns:manage: OWNER/ADMIN
-- ============================================================

INSERT INTO permissions (code, name, description)
VALUES
    ('campaigns:read', 'Read Campaigns',
     'View campaigns, ad groups, ads, offer links, mappings, launch tasks and tracking links'),
    ('campaigns:manage', 'Manage Campaigns',
     'Create and manage campaigns, ad groups, ads, launch tasks, traffic source accounts and tracking links')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code IN ('OWNER', 'ADMIN')
  AND p.code IN ('campaigns:read', 'campaigns:manage')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code = 'MEMBER'
  AND p.code = 'campaigns:read'
ON CONFLICT DO NOTHING;
