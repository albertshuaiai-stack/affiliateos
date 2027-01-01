-- ============================================================
-- V54: Analytics revenue metrics (4.10.3). Migration number per 小稽
-- 2027-01-01 05:0x: 4.10.3 = V54 (single migration; V51-V53 are taken by the
-- renumbered 4.7 baseline; 4.5 reserved band untouched; no second migration).
-- Materialized commission revenue from the 4.7 read-only view commission_facts
-- (current state projection; amounts stay in the original commission currency
-- and are never converted / summed across currencies). Grain: workspace x
-- metric_date x currency x status x offer_id x network_account_id (NULL
-- dimensions are not distinct). Refreshed per day by MetricRefreshDayWriter
-- (delete + insert, idempotent) inside the refresh run (refreshed_by_run_id).
-- ============================================================

CREATE TABLE revenue_metrics (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    metric_date date NOT NULL,
    currency char(3) NOT NULL,
    status varchar(20) NOT NULL,
    offer_id uuid NULL,
    network_account_id uuid NULL,
    commission_amount numeric(18,6) NOT NULL DEFAULT 0,
    commission_count int NOT NULL DEFAULT 0,
    offer_name varchar(200) NULL,
    network_label varchar(160) NULL,
    flags jsonb NOT NULL DEFAULT '[]'::jsonb,
    formula_version varchar(20) NOT NULL,
    refreshed_by_run_id uuid NULL REFERENCES metric_refresh_runs(id) ON DELETE SET NULL,
    refreshed_at timestamptz NOT NULL,
    CONSTRAINT uk_revenue_metrics_grain UNIQUE NULLS NOT DISTINCT (
        workspace_id, metric_date, currency, status, offer_id, network_account_id),
    CONSTRAINT uk_revenue_metrics_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT ck_revenue_metrics_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_revenue_metrics_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'REVERSED')),
    CONSTRAINT ck_revenue_metrics_amount CHECK (commission_amount >= 0 AND scale(commission_amount) <= 6),
    CONSTRAINT ck_revenue_metrics_count CHECK (commission_count >= 0),
    CONSTRAINT ck_revenue_metrics_labels CHECK (
        (offer_name IS NULL OR length(offer_name) <= 200)
        AND (network_label IS NULL OR length(network_label) <= 160)),
    CONSTRAINT ck_revenue_metrics_flags CHECK (jsonb_typeof(flags) = 'array'),
    CONSTRAINT ck_revenue_metrics_formula CHECK (length(trim(formula_version)) > 0)
);

CREATE INDEX ix_revenue_metrics_ws_date ON revenue_metrics (workspace_id, metric_date DESC);
CREATE INDEX ix_revenue_metrics_ws_status ON revenue_metrics (workspace_id, status, metric_date);
CREATE INDEX ix_revenue_metrics_ws_offer ON revenue_metrics (workspace_id, offer_id, metric_date);
CREATE INDEX ix_revenue_metrics_ws_account ON revenue_metrics (workspace_id, network_account_id, metric_date);
CREATE INDEX ix_revenue_metrics_run ON revenue_metrics (refreshed_by_run_id);
