-- ============================================================
-- V50: Analytics anomalies (4.10.5). metric_anomalies: deterministic rule
-- findings evaluated after a refresh (Phase A rules: REVENUE_DROP,
-- SPEND_SPIKE, ZERO_CONVERSION, MISSING_FX, STALE_SOURCE) with an
-- OPEN -> ACKNOWLEDGED -> RESOLVED / OPEN|ACKNOWLEDGED -> DISMISSED state
-- machine. A rule/metric/day/scope can have at most one non-terminal row
-- (partial unique index); re-evaluation updates that row in place, and a
-- finding that appears again after a terminal state creates a new row.
-- ============================================================

CREATE TABLE metric_anomalies (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    rule_code varchar(40) NOT NULL,
    metric_code varchar(40) NOT NULL,
    metric_date date NOT NULL,
    scope_key varchar(200) NOT NULL DEFAULT '',
    scope jsonb NOT NULL DEFAULT '{}'::jsonb,
    observed_value numeric(18,6) NOT NULL,
    baseline_value numeric(18,6) NULL,
    deviation_ratio numeric(18,6) NULL,
    severity varchar(10) NOT NULL,
    currency char(3) NULL,
    status varchar(20) NOT NULL DEFAULT 'OPEN',
    acknowledged_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    acknowledged_at timestamptz NULL,
    resolved_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    resolved_at timestamptz NULL,
    note varchar(500) NULL,
    detected_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_metric_anomalies_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT ck_metric_anomalies_rule CHECK (rule_code ~ '^[A-Z][A-Z0-9_]{1,39}$'),
    CONSTRAINT ck_metric_anomalies_metric CHECK (metric_code ~ '^[a-z][a-z0-9_]{1,39}$'),
    CONSTRAINT ck_metric_anomalies_scope_key CHECK (length(scope_key) <= 200),
    CONSTRAINT ck_metric_anomalies_scope CHECK (jsonb_typeof(scope) = 'object'),
    CONSTRAINT ck_metric_anomalies_deviation CHECK (
        deviation_ratio IS NULL OR (deviation_ratio >= -1 AND deviation_ratio <= 100)),
    CONSTRAINT ck_metric_anomalies_severity CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH')),
    CONSTRAINT ck_metric_anomalies_status CHECK (
        status IN ('OPEN', 'ACKNOWLEDGED', 'RESOLVED', 'DISMISSED')),
    CONSTRAINT ck_metric_anomalies_currency CHECK (currency IS NULL OR currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_metric_anomalies_note CHECK (note IS NULL OR length(note) <= 500),
    CONSTRAINT ck_metric_anomalies_ack_state CHECK (
        (acknowledged_by IS NULL AND acknowledged_at IS NULL)
        OR (acknowledged_by IS NOT NULL AND acknowledged_at IS NOT NULL
            AND status IN ('ACKNOWLEDGED', 'RESOLVED', 'DISMISSED'))),
    CONSTRAINT ck_metric_anomalies_resolved_state CHECK (
        (resolved_by IS NULL AND resolved_at IS NULL)
        OR (resolved_by IS NOT NULL AND resolved_at IS NOT NULL
            AND status IN ('RESOLVED', 'DISMISSED')))
);

CREATE UNIQUE INDEX uk_metric_anomalies_open
    ON metric_anomalies (workspace_id, rule_code, metric_code, metric_date, scope_key)
    WHERE status IN ('OPEN', 'ACKNOWLEDGED');
CREATE INDEX ix_metric_anomalies_ws_status
    ON metric_anomalies (workspace_id, status, detected_at DESC);
CREATE INDEX ix_metric_anomalies_ws_date
    ON metric_anomalies (workspace_id, metric_date);
CREATE INDEX ix_metric_anomalies_ws_rule
    ON metric_anomalies (workspace_id, rule_code, metric_date);
