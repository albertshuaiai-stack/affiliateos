-- ============================================================
-- V35: 4.12.5 usage records (Phase 1) + usage:read permission (OWNER/ADMIN only)
-- Complete SaaS Billing (plans / plan_prices / plan_limits / subscriptions /
-- invoices / invoice_line_items / billing:read / billing:manage) is DEFERRED
-- (P2-01) and deliberately NOT created here. model_pricing is owned by 4.8 and
-- is not created here either (usage_records.model_pricing_id has no FK).
-- V1-V34 are not modified.
-- ============================================================

CREATE TABLE usage_records (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    metric varchar(80) NOT NULL,
    quantity numeric(20,6) NOT NULL,
    unit varchar(20) NOT NULL,
    occurred_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    source_type varchar(40) NOT NULL,
    source_id varchar(128) NULL,
    idempotency_key varchar(200) NOT NULL,
    cost_amount numeric(18,6) NULL,
    cost_currency char(3) NULL,
    model_pricing_id uuid NULL,
    details jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_usage_records_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_usage_records_idem UNIQUE (workspace_id, metric, idempotency_key),
    CONSTRAINT ck_usage_records_metric CHECK (metric ~ '^[A-Z][A-Z0-9_]{1,79}$'),
    CONSTRAINT ck_usage_records_quantity CHECK (quantity >= 0),
    CONSTRAINT ck_usage_records_unit CHECK (length(btrim(unit)) BETWEEN 1 AND 20),
    CONSTRAINT ck_usage_records_source_type CHECK (
        source_type IN ('AGENT_RUN', 'NOTIFICATION_DELIVERY', 'API', 'STORAGE', 'MANUAL', 'SYSTEM', 'AGGREGATE')
    ),
    CONSTRAINT ck_usage_records_idempotency CHECK (length(btrim(idempotency_key)) BETWEEN 1 AND 200),
    CONSTRAINT ck_usage_records_cost CHECK (cost_amount IS NULL OR cost_amount >= 0),
    CONSTRAINT ck_usage_records_currency CHECK (cost_currency IS NULL OR cost_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_usage_records_cost_pair CHECK ((cost_amount IS NULL) = (cost_currency IS NULL)),
    CONSTRAINT ck_usage_records_details CHECK (
        jsonb_typeof(details) = 'object' AND pg_column_size(details) <= 8192
    )
);

CREATE INDEX ix_usage_records_ws_metric_occurred
    ON usage_records (workspace_id, metric, occurred_at DESC);
CREATE INDEX ix_usage_records_ws_occurred
    ON usage_records (workspace_id, occurred_at DESC);
CREATE INDEX ix_usage_records_source
    ON usage_records (source_type, source_id);

-- usage:read -> OWNER/ADMIN only (X-03: MEMBER must not see usage/cost).
-- billing:read / billing:manage are NOT seeded (P2-01 DEFERRED).
INSERT INTO permissions (code, name, description)
VALUES
    ('usage:read', 'Read Usage',
     'View workspace usage records, cost totals and quota alerts')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
CROSS JOIN permissions p
WHERE r.code IN ('OWNER', 'ADMIN')
  AND p.code = 'usage:read'
ON CONFLICT DO NOTHING;
