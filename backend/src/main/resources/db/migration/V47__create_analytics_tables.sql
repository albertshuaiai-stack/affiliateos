-- ============================================================
-- V47: Analytics & Reporting (4.10.1 data layer; 4.10.2 first
-- 4.6-source slice). Formula version v2 (4.10 §4 / 指标词典 v1).
-- Scope of this migration: daily_metrics, campaign_metrics,
-- metric_refresh_runs, workspace_reporting_settings.
-- revenue_metrics / metric_anomalies / export_jobs are added by
-- later 4.10 migrations (next contiguous numbers; not created here).
-- 4.10 only reads 4.6 tracking facts (read-only SQL, no FK to
-- 4.6 tables).
-- ============================================================

CREATE TABLE metric_refresh_runs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    trigger_type varchar(30) NOT NULL,
    source_scope varchar(20) NOT NULL DEFAULT 'ALL',
    window_from date NOT NULL,
    window_to date NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'QUEUED',
    formula_version varchar(20) NOT NULL,
    requested_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    idempotency_key varchar(128) NULL,
    days_total int NOT NULL DEFAULT 0,
    days_succeeded int NOT NULL DEFAULT 0,
    days_failed int NOT NULL DEFAULT 0,
    rows_written bigint NOT NULL DEFAULT 0,
    error_summary varchar(500) NULL,
    started_at timestamptz NULL,
    finished_at timestamptz NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_metric_refresh_runs_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT ck_metric_refresh_runs_trigger CHECK (trigger_type IN (
        'SCHEDULED_INCREMENTAL', 'SCHEDULED_NIGHTLY', 'MANUAL', 'BACKFILL', 'EVENT')),
    CONSTRAINT ck_metric_refresh_runs_scope CHECK (source_scope IN (
        'ALL', 'COST', 'CONVERSION', 'REVENUE')),
    CONSTRAINT ck_metric_refresh_runs_status CHECK (status IN (
        'QUEUED', 'RUNNING', 'SUCCEEDED', 'PARTIAL', 'FAILED')),
    CONSTRAINT ck_metric_refresh_runs_window CHECK (window_from <= window_to),
    CONSTRAINT ck_metric_refresh_runs_formula CHECK (length(trim(formula_version)) > 0),
    CONSTRAINT ck_metric_refresh_runs_counts CHECK (
        days_total >= 0 AND days_succeeded >= 0 AND days_failed >= 0
        AND rows_written >= 0
        AND days_total = days_succeeded + days_failed),
    CONSTRAINT ck_metric_refresh_runs_idem CHECK (
        idempotency_key IS NULL
        OR (length(trim(idempotency_key)) > 0 AND length(idempotency_key) <= 128)),
    CONSTRAINT ck_metric_refresh_runs_error CHECK (
        error_summary IS NULL OR length(error_summary) <= 500)
);

-- Single active (QUEUED/RUNNING) refresh per workspace (4.10 §3.4/§7).
CREATE UNIQUE INDEX uk_metric_refresh_runs_active
    ON metric_refresh_runs (workspace_id)
    WHERE status IN ('QUEUED', 'RUNNING');
CREATE UNIQUE INDEX uk_metric_refresh_runs_idem
    ON metric_refresh_runs (workspace_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_metric_refresh_runs_ws_status_created
    ON metric_refresh_runs (workspace_id, status, created_at DESC);

CREATE TABLE workspace_reporting_settings (
    workspace_id uuid PRIMARY KEY REFERENCES workspaces(id) ON DELETE RESTRICT,
    display_timezone varchar(64) NOT NULL DEFAULT 'UTC',
    week_start smallint NOT NULL DEFAULT 1,
    updated_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_reporting_settings_timezone CHECK (length(trim(display_timezone)) > 0),
    CONSTRAINT ck_reporting_settings_week_start CHECK (week_start BETWEEN 1 AND 7)
);

CREATE TABLE daily_metrics (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    metric_date date NOT NULL,
    currency char(3) NOT NULL,
    impressions bigint NOT NULL DEFAULT 0,
    clicks bigint NOT NULL DEFAULT 0,
    cost_amount numeric(18,6) NOT NULL DEFAULT 0,
    conversions_pending int NOT NULL DEFAULT 0,
    conversions_approved int NOT NULL DEFAULT 0,
    conversions_rejected int NOT NULL DEFAULT 0,
    conversions_reversed int NOT NULL DEFAULT 0,
    commission_pending numeric(18,6) NOT NULL DEFAULT 0,
    commission_approved numeric(18,6) NOT NULL DEFAULT 0,
    commission_rejected numeric(18,6) NOT NULL DEFAULT 0,
    commission_reversed numeric(18,6) NOT NULL DEFAULT 0,
    unmatched_conversions int NOT NULL DEFAULT 0,
    unmatched_commission numeric(18,6) NOT NULL DEFAULT 0,
    fx_rate_avg numeric(18,8) NULL,
    flags jsonb NOT NULL DEFAULT '[]'::jsonb,
    formula_version varchar(20) NOT NULL,
    refreshed_by_run_id uuid NULL REFERENCES metric_refresh_runs(id) ON DELETE SET NULL,
    refreshed_at timestamptz NOT NULL,
    CONSTRAINT uk_daily_metrics_grain UNIQUE (workspace_id, metric_date, currency),
    CONSTRAINT uk_daily_metrics_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT ck_daily_metrics_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_daily_metrics_cost CHECK (
        impressions >= 0 AND clicks >= 0 AND cost_amount >= 0 AND scale(cost_amount) <= 6),
    CONSTRAINT ck_daily_metrics_conversions CHECK (
        conversions_pending >= 0 AND conversions_approved >= 0
        AND conversions_rejected >= 0 AND conversions_reversed >= 0
        AND unmatched_conversions >= 0),
    CONSTRAINT ck_daily_metrics_commission CHECK (
        commission_pending >= 0 AND commission_approved >= 0
        AND commission_rejected >= 0 AND commission_reversed >= 0
        AND unmatched_commission >= 0 AND scale(unmatched_commission) <= 6),
    CONSTRAINT ck_daily_metrics_fx CHECK (fx_rate_avg IS NULL OR fx_rate_avg > 0),
    CONSTRAINT ck_daily_metrics_flags CHECK (jsonb_typeof(flags) = 'array'),
    CONSTRAINT ck_daily_metrics_formula CHECK (length(trim(formula_version)) > 0)
);

CREATE INDEX ix_daily_metrics_ws_date ON daily_metrics (workspace_id, metric_date DESC);
CREATE INDEX ix_daily_metrics_run ON daily_metrics (refreshed_by_run_id);

CREATE TABLE campaign_metrics (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    metric_date date NOT NULL,
    currency char(3) NOT NULL,
    campaign_id uuid NULL,
    offer_id uuid NULL,
    channel varchar(40) NULL,
    content_asset_id uuid NULL,
    campaign_name varchar(200) NULL,
    offer_name varchar(200) NULL,
    channel_label varchar(120) NULL,
    content_title varchar(300) NULL,
    impressions bigint NOT NULL DEFAULT 0,
    clicks bigint NOT NULL DEFAULT 0,
    cost_amount numeric(18,6) NOT NULL DEFAULT 0,
    conversions_pending int NOT NULL DEFAULT 0,
    conversions_approved int NOT NULL DEFAULT 0,
    conversions_rejected int NOT NULL DEFAULT 0,
    conversions_reversed int NOT NULL DEFAULT 0,
    commission_pending numeric(18,6) NOT NULL DEFAULT 0,
    commission_approved numeric(18,6) NOT NULL DEFAULT 0,
    commission_rejected numeric(18,6) NOT NULL DEFAULT 0,
    commission_reversed numeric(18,6) NOT NULL DEFAULT 0,
    fx_rate_avg numeric(18,8) NULL,
    flags jsonb NOT NULL DEFAULT '[]'::jsonb,
    formula_version varchar(20) NOT NULL,
    refreshed_by_run_id uuid NULL REFERENCES metric_refresh_runs(id) ON DELETE SET NULL,
    refreshed_at timestamptz NOT NULL,
    CONSTRAINT uk_campaign_metrics_grain UNIQUE NULLS NOT DISTINCT (
        workspace_id, metric_date, currency, campaign_id, offer_id, channel, content_asset_id),
    CONSTRAINT uk_campaign_metrics_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT ck_campaign_metrics_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_campaign_metrics_cost CHECK (
        impressions >= 0 AND clicks >= 0 AND cost_amount >= 0 AND scale(cost_amount) <= 6),
    CONSTRAINT ck_campaign_metrics_conversions CHECK (
        conversions_pending >= 0 AND conversions_approved >= 0
        AND conversions_rejected >= 0 AND conversions_reversed >= 0),
    CONSTRAINT ck_campaign_metrics_commission CHECK (
        commission_pending >= 0 AND commission_approved >= 0
        AND commission_rejected >= 0 AND commission_reversed >= 0),
    CONSTRAINT ck_campaign_metrics_fx CHECK (fx_rate_avg IS NULL OR fx_rate_avg > 0),
    CONSTRAINT ck_campaign_metrics_flags CHECK (jsonb_typeof(flags) = 'array'),
    CONSTRAINT ck_campaign_metrics_formula CHECK (length(trim(formula_version)) > 0),
    CONSTRAINT ck_campaign_metrics_dim_lengths CHECK (
        (campaign_name IS NULL OR length(campaign_name) <= 200)
        AND (offer_name IS NULL OR length(offer_name) <= 200)
        AND (channel_label IS NULL OR length(channel_label) <= 120)
        AND (content_title IS NULL OR length(content_title) <= 300))
);

CREATE INDEX ix_campaign_metrics_ws_date ON campaign_metrics (workspace_id, metric_date DESC);
CREATE INDEX ix_campaign_metrics_ws_campaign_date ON campaign_metrics (workspace_id, campaign_id, metric_date);
CREATE INDEX ix_campaign_metrics_ws_offer_date ON campaign_metrics (workspace_id, offer_id, metric_date);
CREATE INDEX ix_campaign_metrics_ws_channel_date ON campaign_metrics (workspace_id, channel, metric_date);
CREATE INDEX ix_campaign_metrics_ws_content_date ON campaign_metrics (workspace_id, content_asset_id, metric_date);
CREATE INDEX ix_campaign_metrics_run ON campaign_metrics (refreshed_by_run_id);
