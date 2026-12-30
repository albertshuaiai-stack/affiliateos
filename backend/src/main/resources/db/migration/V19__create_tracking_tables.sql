-- ============================================================
-- V19: Tracking / Attribution / Google Ads metrics / reconciliation (4.6 Phase A, design v0.2 §3 + §15)
-- Tables: fx_rates (GLOBAL reference, append-only), network_account_webhooks, webhook_events,
-- conversions, conversion_status_history, attribution_records (unified model, versioned),
-- google_ads_metric_batches, google_ads_daily_metrics, reconciliation_runs, reconciliation_records,
-- data_sync_state, metric_day_state, data_quality_events.
-- 4.6.1 (offer link checks) is feature-flag OFF in Phase A: no tables created.
-- V1-V18 are not modified.
-- ============================================================

-- ---------- global reference (no workspace_id, append-only) ----------
CREATE TABLE fx_rates (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    base_currency char(3) NOT NULL,
    quote_currency char(3) NOT NULL,
    rate numeric(18,8) NOT NULL,
    effective_from date NOT NULL,
    version int NOT NULL,
    fetched_at timestamptz NOT NULL,
    source varchar(40) NOT NULL,
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_fx_rates_pair_date_version UNIQUE (base_currency, quote_currency, effective_from, version),
    CONSTRAINT ck_fx_rates_rate CHECK (rate > 0),
    CONSTRAINT ck_fx_rates_currency CHECK (base_currency ~ '^[A-Z]{3}$' AND quote_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_fx_rates_pair CHECK (base_currency <> quote_currency),
    CONSTRAINT ck_fx_rates_version CHECK (version >= 1),
    CONSTRAINT ck_fx_rates_source CHECK (source IN ('MANUAL', 'CONFIG', 'API'))
);
CREATE INDEX ix_fx_rates_lookup ON fx_rates (base_currency, quote_currency, effective_from DESC, version DESC);

-- ---------- per network-account postback token (1:1) ----------
CREATE TABLE network_account_webhooks (
    account_id uuid PRIMARY KEY,
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    token_hash char(64) NOT NULL,
    token_version int NOT NULL DEFAULT 1,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    rotated_at timestamptz NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_network_account_webhooks_token_hash UNIQUE (token_hash),
    CONSTRAINT uk_network_account_webhooks_account_ws UNIQUE (account_id, workspace_id),
    CONSTRAINT fk_network_account_webhooks_account_ws
        FOREIGN KEY (account_id, workspace_id) REFERENCES network_accounts (id, workspace_id) ON DELETE CASCADE,
    CONSTRAINT ck_network_account_webhooks_token_hash CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_network_account_webhooks_version CHECK (token_version >= 1),
    CONSTRAINT ck_network_account_webhooks_status CHECK (status IN ('ACTIVE', 'REVOKED'))
);
CREATE INDEX ix_network_account_webhooks_workspace ON network_account_webhooks (workspace_id, status);

-- ---------- inbound webhook envelopes (dedupe / audit trail) ----------
CREATE TABLE webhook_events (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    network_account_id uuid NOT NULL,
    source_type varchar(30) NOT NULL DEFAULT 'AFFILIATE_POSTBACK',
    event_fingerprint char(64) NOT NULL,
    auth_result varchar(20) NOT NULL DEFAULT 'OK',
    processing_status varchar(20) NOT NULL,
    content_type varchar(100) NULL,
    remote_ip inet NULL,
    raw_payload jsonb NULL,
    received_at timestamptz NOT NULL DEFAULT now(),
    processed_at timestamptz NULL,
    error_code varchar(60) NULL,
    CONSTRAINT uk_webhook_events_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_webhook_events_fingerprint UNIQUE (workspace_id, network_account_id, source_type, event_fingerprint),
    CONSTRAINT fk_webhook_events_account_ws
        FOREIGN KEY (network_account_id, workspace_id) REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_webhook_events_fingerprint CHECK (event_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_webhook_events_source CHECK (source_type IN ('AFFILIATE_POSTBACK')),
    CONSTRAINT ck_webhook_events_auth CHECK (auth_result IN ('OK', 'BAD_TOKEN', 'BAD_SIGNATURE', 'REPLAY')),
    CONSTRAINT ck_webhook_events_status CHECK (processing_status IN ('RECEIVED', 'PROCESSED', 'DUPLICATE', 'UNMATCHED', 'IGNORED', 'FAILED')),
    CONSTRAINT ck_webhook_events_raw_payload_size CHECK (raw_payload IS NULL OR pg_column_size(raw_payload) <= 32768)
);
CREATE INDEX ix_webhook_events_ws_received ON webhook_events (workspace_id, received_at DESC);
CREATE INDEX ix_webhook_events_status ON webhook_events (processing_status);
CREATE INDEX ix_webhook_events_account_received ON webhook_events (network_account_id, received_at DESC);

-- ---------- normalized conversions (idempotent per network account + external id) ----------
CREATE TABLE conversions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    network_account_id uuid NOT NULL,
    external_conversion_id varchar(255) NOT NULL,
    external_order_id varchar(255) NULL,
    status varchar(20) NOT NULL,
    match_status varchar(20) NOT NULL DEFAULT 'UNMATCHED',
    amount numeric(18,6) NULL,
    amount_currency char(3) NULL,
    commission_amount numeric(18,6) NULL,
    commission_currency char(3) NULL,
    conversion_time timestamptz NULL,
    received_at timestamptz NOT NULL DEFAULT now(),
    last_event_at timestamptz NOT NULL DEFAULT now(),
    subid_raw varchar(1024) NULL,
    subid2_raw varchar(1024) NULL,
    traffic_source varchar(40) NOT NULL DEFAULT 'GOOGLE_ADS',
    external_account_id varchar(64) NULL,
    external_campaign_id varchar(64) NULL,
    external_adgroup_id varchar(64) NULL,
    external_ad_id varchar(64) NULL,
    external_click_id varchar(255) NULL,
    attribution_method varchar(40) NOT NULL DEFAULT 'PLATFORM_LAST_CLICK_SUBID',
    attribution_window varchar(20) NOT NULL DEFAULT 'platform',
    attribution_version int NOT NULL DEFAULT 1,
    attribution_model_version varchar(20) NOT NULL DEFAULT 'v1',
    google_ads_customer_id varchar(64) NULL,
    google_ads_campaign_id varchar(64) NULL,
    google_ads_adgroup_id varchar(64) NULL,
    gclid varchar(128) NULL,
    campaign_id uuid NULL,
    adgroup_id uuid NULL,
    offer_id uuid NULL,
    attribution_level varchar(20) NOT NULL DEFAULT 'NONE',
    campaign_local_date date NULL,
    is_test boolean NOT NULL DEFAULT false,
    first_webhook_event_id uuid NULL,
    last_webhook_event_id uuid NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_conversions_account_external UNIQUE (network_account_id, external_conversion_id),
    CONSTRAINT uk_conversions_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_conversions_account_ws
        FOREIGN KEY (network_account_id, workspace_id) REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_conversions_first_event_ws
        FOREIGN KEY (first_webhook_event_id, workspace_id) REFERENCES webhook_events (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_conversions_last_event_ws
        FOREIGN KEY (last_webhook_event_id, workspace_id) REFERENCES webhook_events (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_conversions_campaign_ws
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_conversions_adgroup_ws
        FOREIGN KEY (adgroup_id, workspace_id) REFERENCES ad_groups (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_conversions_offer_ws
        FOREIGN KEY (offer_id, workspace_id) REFERENCES offers (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_conversions_external_id CHECK (length(trim(external_conversion_id)) > 0),
    CONSTRAINT ck_conversions_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'REVERSED')),
    CONSTRAINT ck_conversions_match_status CHECK (match_status IN ('MATCHED', 'UNMATCHED', 'AMBIGUOUS')),
    CONSTRAINT ck_conversions_attribution_level CHECK (attribution_level IN ('AD', 'CLICK', 'ADGROUP', 'CAMPAIGN', 'NONE')),
    CONSTRAINT ck_conversions_amount CHECK (amount IS NULL OR (amount >= 0 AND scale(amount) <= 6)),
    CONSTRAINT ck_conversions_commission CHECK (commission_amount IS NULL OR (commission_amount >= 0 AND scale(commission_amount) <= 6)),
    CONSTRAINT ck_conversions_amount_currency CHECK (amount_currency IS NULL OR amount_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_conversions_commission_currency CHECK (commission_currency IS NULL OR commission_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_conversions_attribution_version CHECK (attribution_version >= 1),
    CONSTRAINT ck_conversions_attribution_method CHECK (attribution_method IN ('PLATFORM_LAST_CLICK_SUBID', 'PLATFORM_LAST_CLICK_CLICKID', 'MANUAL', 'NONE'))
);
CREATE INDEX ix_conversions_ws_time ON conversions (workspace_id, conversion_time DESC);
CREATE INDEX ix_conversions_ws_status ON conversions (workspace_id, status);
CREATE INDEX ix_conversions_campaign_time ON conversions (campaign_id, conversion_time DESC);
CREATE INDEX ix_conversions_offer_time ON conversions (offer_id, conversion_time DESC);
CREATE INDEX ix_conversions_ws_match ON conversions (workspace_id, match_status);
CREATE INDEX ix_conversions_ws_extkey ON conversions (workspace_id, traffic_source, external_account_id, external_campaign_id, external_adgroup_id);
CREATE INDEX ix_conversions_ws_local_date ON conversions (workspace_id, campaign_local_date);

-- ---------- conversion status changes (append-only) ----------
CREATE TABLE conversion_status_history (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    conversion_id uuid NOT NULL,
    from_status varchar(20) NULL,
    to_status varchar(20) NOT NULL,
    source_webhook_event_id uuid NULL,
    reason varchar(200) NULL,
    occurred_at timestamptz NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_conversion_status_history_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_conversion_status_history_conversion_ws
        FOREIGN KEY (conversion_id, workspace_id) REFERENCES conversions (id, workspace_id) ON DELETE CASCADE,
    CONSTRAINT fk_conversion_status_history_event_ws
        FOREIGN KEY (source_webhook_event_id, workspace_id) REFERENCES webhook_events (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_conversion_status_history_from CHECK (from_status IS NULL OR from_status IN ('PENDING', 'APPROVED', 'REJECTED', 'REVERSED')),
    CONSTRAINT ck_conversion_status_history_to CHECK (to_status IN ('PENDING', 'APPROVED', 'REJECTED', 'REVERSED'))
);
CREATE INDEX ix_conversion_status_history_conversion ON conversion_status_history (conversion_id, created_at);
CREATE INDEX ix_conversion_status_history_ws ON conversion_status_history (workspace_id, created_at);

-- ---------- attribution records (1 conversion : N versions, exactly 1 current) ----------
CREATE TABLE attribution_records (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    conversion_id uuid NOT NULL,
    network_account_id uuid NOT NULL,
    traffic_source varchar(40) NOT NULL DEFAULT 'GOOGLE_ADS',
    external_account_id varchar(64) NOT NULL DEFAULT '',
    external_campaign_id varchar(64) NOT NULL DEFAULT '',
    external_adgroup_id varchar(64) NOT NULL DEFAULT '',
    external_ad_id varchar(64) NOT NULL DEFAULT '',
    external_click_id varchar(255) NULL,
    google_ads_customer_id varchar(64) NULL,
    google_ads_campaign_id varchar(64) NULL,
    google_ads_adgroup_id varchar(64) NULL,
    gclid varchar(128) NULL,
    campaign_id uuid NULL,
    adgroup_id uuid NULL,
    internal_ad_id uuid NULL,
    offer_id uuid NULL,
    attribution_level varchar(20) NOT NULL DEFAULT 'NONE',
    attribution_status varchar(20) NOT NULL DEFAULT 'UNMATCHED',
    attribution_method varchar(40) NOT NULL DEFAULT 'PLATFORM_LAST_CLICK_SUBID',
    attribution_window varchar(20) NOT NULL DEFAULT 'platform',
    attribution_model_version varchar(20) NOT NULL DEFAULT 'v1',
    attribution_version int NOT NULL DEFAULT 1,
    is_current boolean NOT NULL DEFAULT true,
    adapter_params jsonb NULL,
    params_schema_version varchar(20) NULL,
    rule_version varchar(20) NOT NULL,
    raw_subid varchar(1024) NULL,
    raw_subid2 varchar(1024) NULL,
    matched_at timestamptz NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_attribution_records_version UNIQUE (workspace_id, conversion_id, attribution_version),
    CONSTRAINT uk_attribution_records_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_attribution_records_conversion_ws
        FOREIGN KEY (conversion_id, workspace_id) REFERENCES conversions (id, workspace_id) ON DELETE CASCADE,
    CONSTRAINT fk_attribution_records_account_ws
        FOREIGN KEY (network_account_id, workspace_id) REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_attribution_records_campaign_ws
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_attribution_records_adgroup_ws
        FOREIGN KEY (adgroup_id, workspace_id) REFERENCES ad_groups (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_attribution_records_offer_ws
        FOREIGN KEY (offer_id, workspace_id) REFERENCES offers (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_attribution_records_level CHECK (attribution_level IN ('AD', 'CLICK', 'ADGROUP', 'CAMPAIGN', 'NONE')),
    CONSTRAINT ck_attribution_records_status CHECK (attribution_status IN ('ATTRIBUTED', 'PARTIAL', 'UNMATCHED', 'AMBIGUOUS')),
    CONSTRAINT ck_attribution_records_method CHECK (attribution_method IN ('PLATFORM_LAST_CLICK_SUBID', 'PLATFORM_LAST_CLICK_CLICKID', 'MANUAL', 'NONE')),
    CONSTRAINT ck_attribution_records_version CHECK (attribution_version >= 1),
    CONSTRAINT ck_attribution_records_adapter_params_size CHECK (adapter_params IS NULL OR pg_column_size(adapter_params) <= 8192),
    CONSTRAINT ck_attribution_records_rule_version CHECK (length(trim(rule_version)) > 0)
);
CREATE UNIQUE INDEX uk_attribution_records_current ON attribution_records (workspace_id, conversion_id) WHERE is_current;
CREATE INDEX ix_attribution_records_lookup ON attribution_records (workspace_id, traffic_source, external_account_id, external_campaign_id, external_adgroup_id);
CREATE INDEX ix_attribution_records_status ON attribution_records (workspace_id, attribution_status);
CREATE INDEX ix_attribution_records_campaign ON attribution_records (workspace_id, campaign_id);

-- ---------- Google Ads metric batches (idempotent push) ----------
CREATE TABLE google_ads_metric_batches (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    traffic_source_account_id uuid NOT NULL,
    batch_id uuid NOT NULL,
    row_count int NOT NULL,
    accepted_count int NOT NULL,
    rejected_count int NOT NULL DEFAULT 0,
    rows_expected int NULL,
    status varchar(20) NOT NULL,
    batch_kind varchar(20) NOT NULL DEFAULT 'PUSH',
    report_date_from date NULL,
    report_date_to date NULL,
    error_summary varchar(500) NULL,
    raw_hash char(64) NULL,
    received_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_google_ads_metric_batches_batch UNIQUE (workspace_id, traffic_source_account_id, batch_id),
    CONSTRAINT uk_google_ads_metric_batches_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_google_ads_metric_batches_account_ws
        FOREIGN KEY (traffic_source_account_id, workspace_id) REFERENCES traffic_source_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_google_ads_metric_batches_status CHECK (status IN ('PROCESSED', 'REJECTED')),
    CONSTRAINT ck_google_ads_metric_batches_kind CHECK (batch_kind IN ('PUSH', 'PULL', 'BACKFILL')),
    CONSTRAINT ck_google_ads_metric_batches_counts CHECK (row_count >= 0 AND accepted_count >= 0 AND rejected_count >= 0),
    CONSTRAINT ck_google_ads_metric_batches_expected CHECK (rows_expected IS NULL OR rows_expected >= 0),
    CONSTRAINT ck_google_ads_metric_batches_raw_hash CHECK (raw_hash IS NULL OR raw_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_google_ads_metric_batches_dates CHECK (report_date_from IS NULL OR report_date_to IS NULL OR report_date_from <= report_date_to)
);
CREATE INDEX ix_google_ads_metric_batches_ws_received ON google_ads_metric_batches (workspace_id, received_at DESC);

-- ---------- Google Ads daily metrics (campaign / adgroup rows; '' sentinel for campaign rows) ----------
CREATE TABLE google_ads_daily_metrics (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    google_ads_customer_id varchar(64) NOT NULL,
    traffic_source_account_id uuid NULL,
    google_ads_campaign_id varchar(64) NOT NULL,
    google_ads_adgroup_id varchar(64) NOT NULL DEFAULT '',
    report_date date NOT NULL,
    impressions bigint NOT NULL DEFAULT 0,
    clicks bigint NOT NULL DEFAULT 0,
    cost numeric(18,6) NOT NULL DEFAULT 0,
    currency char(3) NOT NULL,
    source varchar(20) NOT NULL DEFAULT 'ADS_FRONT_PUSH',
    batch_id uuid NULL,
    received_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_google_ads_daily_metrics_cell UNIQUE (workspace_id, google_ads_customer_id, google_ads_campaign_id, google_ads_adgroup_id, report_date),
    CONSTRAINT uk_google_ads_daily_metrics_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_google_ads_daily_metrics_account_ws
        FOREIGN KEY (traffic_source_account_id, workspace_id) REFERENCES traffic_source_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_google_ads_daily_metrics_batch_ws
        FOREIGN KEY (batch_id, workspace_id) REFERENCES google_ads_metric_batches (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_google_ads_daily_metrics_values CHECK (impressions >= 0 AND clicks >= 0 AND cost >= 0 AND scale(cost) <= 6),
    CONSTRAINT ck_google_ads_daily_metrics_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_google_ads_daily_metrics_customer CHECK (google_ads_customer_id ~ '^[0-9]{4,33}$'),
    CONSTRAINT ck_google_ads_daily_metrics_source CHECK (source IN ('ADS_FRONT_PUSH', 'GOOGLE_ADS_API_PULL'))
);
CREATE INDEX ix_google_ads_daily_metrics_ws_date ON google_ads_daily_metrics (workspace_id, report_date);
CREATE INDEX ix_google_ads_daily_metrics_ws_campaign_date ON google_ads_daily_metrics (workspace_id, google_ads_campaign_id, report_date);

-- ---------- reconciliation runs / snapshot records ----------
CREATE TABLE reconciliation_runs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    window_from date NOT NULL,
    window_to date NOT NULL,
    as_of timestamptz NOT NULL,
    trigger varchar(20) NOT NULL,
    status varchar(20) NOT NULL,
    cell_count int NOT NULL DEFAULT 0,
    flagged_count int NOT NULL DEFAULT 0,
    error_summary varchar(500) NULL,
    started_at timestamptz NOT NULL,
    finished_at timestamptz NULL,
    CONSTRAINT uk_reconciliation_runs_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT ck_reconciliation_runs_trigger CHECK (trigger IN ('EVENT', 'SCHEDULED', 'MANUAL', 'REMATCH')),
    CONSTRAINT ck_reconciliation_runs_status CHECK (status IN ('RUNNING', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT ck_reconciliation_runs_counts CHECK (cell_count >= 0 AND flagged_count >= 0),
    CONSTRAINT ck_reconciliation_runs_window CHECK (window_from <= window_to)
);
CREATE INDEX ix_reconciliation_runs_ws_started ON reconciliation_runs (workspace_id, started_at DESC);

CREATE TABLE reconciliation_records (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id uuid NULL,
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    google_ads_customer_id varchar(64) NOT NULL,
    traffic_source_account_id uuid NULL,
    google_ads_campaign_id varchar(64) NOT NULL,
    google_ads_adgroup_id varchar(64) NOT NULL DEFAULT '',
    campaign_id uuid NULL,
    adgroup_id uuid NULL,
    offer_id uuid NULL,
    report_date date NOT NULL,
    cost_currency char(3) NOT NULL,
    clicks bigint NULL,
    impressions bigint NULL,
    cost_amount numeric(18,6) NULL,
    conversions_pending int NOT NULL DEFAULT 0,
    conversions_approved int NOT NULL DEFAULT 0,
    conversions_rejected int NOT NULL DEFAULT 0,
    conversions_reversed int NOT NULL DEFAULT 0,
    commission_pending numeric(18,6) NOT NULL DEFAULT 0,
    commission_approved numeric(18,6) NOT NULL DEFAULT 0,
    commission_rejected numeric(18,6) NOT NULL DEFAULT 0,
    commission_reversed numeric(18,6) NOT NULL DEFAULT 0,
    commission_currency char(3) NULL,
    commission_approved_normalized numeric(18,6) NULL,
    fx_rate numeric(18,8) NULL,
    fx_source varchar(40) NULL,
    fx_effective_date date NULL,
    fx_version int NULL,
    roas numeric(18,6) NULL,
    epc numeric(18,6) NULL,
    cpa numeric(18,6) NULL,
    conversion_rate numeric(18,6) NULL,
    status varchar(20) NOT NULL,
    data_state varchar(20) NOT NULL,
    attribution_model_version varchar(20) NOT NULL DEFAULT 'v1',
    metric_formula_version varchar(20) NOT NULL DEFAULT 'v2',
    freshness_at timestamptz NULL,
    completeness varchar(20) NULL,
    flags jsonb NOT NULL DEFAULT '[]'::jsonb,
    quality_flags jsonb NOT NULL DEFAULT '[]'::jsonb,
    as_of timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_reconciliation_records_snapshot UNIQUE (workspace_id, google_ads_customer_id, google_ads_campaign_id, google_ads_adgroup_id, report_date, as_of),
    CONSTRAINT uk_reconciliation_records_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_reconciliation_records_run_ws
        FOREIGN KEY (run_id, workspace_id) REFERENCES reconciliation_runs (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_reconciliation_records_account_ws
        FOREIGN KEY (traffic_source_account_id, workspace_id) REFERENCES traffic_source_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_reconciliation_records_campaign_ws
        FOREIGN KEY (campaign_id, workspace_id) REFERENCES campaigns (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_reconciliation_records_adgroup_ws
        FOREIGN KEY (adgroup_id, workspace_id) REFERENCES ad_groups (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_reconciliation_records_offer_ws
        FOREIGN KEY (offer_id, workspace_id) REFERENCES offers (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_reconciliation_records_counts CHECK (
        conversions_pending >= 0 AND conversions_approved >= 0 AND conversions_rejected >= 0 AND conversions_reversed >= 0),
    CONSTRAINT ck_reconciliation_records_cost CHECK (clicks IS NULL OR clicks >= 0),
    CONSTRAINT ck_reconciliation_records_impressions CHECK (impressions IS NULL OR impressions >= 0),
    CONSTRAINT ck_reconciliation_records_cost_amount CHECK (cost_amount IS NULL OR cost_amount >= 0),
    CONSTRAINT ck_reconciliation_records_fx CHECK (fx_rate IS NULL OR fx_rate > 0),
    CONSTRAINT ck_reconciliation_records_status CHECK (status IN ('PROVISIONAL', 'FINAL')),
    CONSTRAINT ck_reconciliation_records_data_state CHECK (data_state IN ('PROVISIONAL', 'FINAL')),
    CONSTRAINT ck_reconciliation_records_completeness CHECK (completeness IS NULL OR completeness IN ('PROVISIONAL', 'COMPLETE', 'PARTIAL', 'UNKNOWN')),
    CONSTRAINT ck_reconciliation_records_cost_currency CHECK (cost_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_reconciliation_records_commission_currency CHECK (commission_currency IS NULL OR commission_currency ~ '^[A-Z]{3}$')
);
CREATE INDEX ix_reconciliation_records_ws_date ON reconciliation_records (workspace_id, report_date DESC);
CREATE INDEX ix_reconciliation_records_ws_campaign_date ON reconciliation_records (workspace_id, campaign_id, report_date);

-- ---------- data freshness / completeness / quality (P1-03) ----------
CREATE TABLE data_sync_state (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    traffic_source varchar(40) NOT NULL,
    traffic_source_account_id uuid NOT NULL,
    last_attempt_at timestamptz NULL,
    last_success_at timestamptz NULL,
    last_push_batch_id uuid NULL,
    last_report_date date NULL,
    push_interval_seconds int NULL,
    stale_after_seconds int NULL,
    status varchar(20) NOT NULL DEFAULT 'UNKNOWN',
    status_changed_at timestamptz NULL,
    consecutive_failures int NOT NULL DEFAULT 0,
    last_error_category varchar(60) NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_data_sync_state_account UNIQUE (workspace_id, traffic_source_account_id),
    CONSTRAINT uk_data_sync_state_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_data_sync_state_account_ws
        FOREIGN KEY (traffic_source_account_id, workspace_id) REFERENCES traffic_source_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_data_sync_state_status CHECK (status IN ('FRESH', 'STALE', 'UNKNOWN', 'DISCONNECTED')),
    CONSTRAINT ck_data_sync_state_intervals CHECK (
        (push_interval_seconds IS NULL OR push_interval_seconds > 0)
        AND (stale_after_seconds IS NULL OR stale_after_seconds > 0)),
    CONSTRAINT ck_data_sync_state_failures CHECK (consecutive_failures >= 0)
);
CREATE INDEX ix_data_sync_state_ws_status ON data_sync_state (workspace_id, status);

CREATE TABLE metric_day_state (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    traffic_source varchar(40) NOT NULL,
    traffic_source_account_id uuid NOT NULL,
    report_date date NOT NULL,
    expected_rows int NULL,
    received_rows int NULL,
    missing_rows int NULL,
    missing_keys jsonb NULL,
    coverage_ratio numeric(9,6) NULL,
    cutoff_at timestamptz NOT NULL,
    state varchar(20) NOT NULL,
    computed_at timestamptz NULL,
    quality_flag varchar(10) NOT NULL DEFAULT 'OK',
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_metric_day_state_cell UNIQUE (workspace_id, traffic_source_account_id, report_date),
    CONSTRAINT uk_metric_day_state_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_metric_day_state_account_ws
        FOREIGN KEY (traffic_source_account_id, workspace_id) REFERENCES traffic_source_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_metric_day_state_state CHECK (state IN ('PROVISIONAL', 'COMPLETE', 'PARTIAL', 'UNKNOWN')),
    CONSTRAINT ck_metric_day_state_flag CHECK (quality_flag IN ('OK', 'WARN', 'FAIL')),
    CONSTRAINT ck_metric_day_state_counts CHECK (
        (expected_rows IS NULL OR expected_rows >= 0)
        AND (received_rows IS NULL OR received_rows >= 0)
        AND (missing_rows IS NULL OR missing_rows >= 0)),
    CONSTRAINT ck_metric_day_state_ratio CHECK (coverage_ratio IS NULL OR (coverage_ratio >= 0 AND coverage_ratio <= 1)),
    CONSTRAINT ck_metric_day_state_missing_size CHECK (missing_keys IS NULL OR pg_column_size(missing_keys) <= 8192)
);
CREATE INDEX ix_metric_day_state_ws_date ON metric_day_state (workspace_id, report_date);

CREATE TABLE data_quality_events (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    traffic_source varchar(40) NOT NULL,
    traffic_source_account_id uuid NULL,
    report_date date NULL,
    entity_type varchar(40) NULL,
    entity_id uuid NULL,
    code varchar(60) NOT NULL,
    severity varchar(10) NOT NULL,
    message varchar(500) NULL,
    details jsonb NULL,
    detected_at timestamptz NOT NULL DEFAULT now(),
    resolved_at timestamptz NULL,
    resolved_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    dedupe_key varchar(255) NULL,
    CONSTRAINT uk_data_quality_events_dedupe UNIQUE (workspace_id, dedupe_key),
    CONSTRAINT uk_data_quality_events_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_data_quality_events_account_ws
        FOREIGN KEY (traffic_source_account_id, workspace_id) REFERENCES traffic_source_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_data_quality_events_code CHECK (length(trim(code)) > 0),
    CONSTRAINT ck_data_quality_events_severity CHECK (severity IN ('INFO', 'WARN', 'ERROR')),
    CONSTRAINT ck_data_quality_events_details_size CHECK (details IS NULL OR pg_column_size(details) <= 4096)
);
CREATE INDEX ix_data_quality_events_ws_detected ON data_quality_events (workspace_id, detected_at DESC);
CREATE INDEX ix_data_quality_events_ws_code ON data_quality_events (workspace_id, code, resolved_at);
