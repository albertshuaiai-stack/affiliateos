-- ============================================================
-- V51: 4.7 Commission & Revenue (Phase A): immutable ledger, observations, estimates,
-- adjustments (4-eyes), projection, settlements/payouts, commission reconciliation.
-- P0-03 immutable-ledger model + R3-02 dual-time columns: every as_of-relevant table has
--   effective_at (business occurrence) and recorded_at (system record; as_of gates on recorded_at <= as_of).
-- V1-V50 are not modified (renumbered from V22-V24 by the 2027-01-01 migration range shift A).
-- ============================================================

CREATE TABLE commission_platform_observations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    conversion_id uuid NOT NULL,
    offer_id uuid NOT NULL,
    campaign_id uuid NULL,
    network_account_id uuid NOT NULL,
    observed_status varchar(20) NOT NULL,
    raw_amount numeric(18,6) NULL,
    raw_currency char(3) NULL,
    raw_commission_amount numeric(18,6) NULL,
    raw_commission_currency char(3) NULL,
    conversion_time timestamptz NOT NULL,
    campaign_local_date date NULL,
    metric_date date NOT NULL,
    source_kind varchar(20) NOT NULL,
    source_event_id varchar(120) NULL,
    source_webhook_event_id uuid NULL,
    observation_fingerprint char(64) NOT NULL,
    effective_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    observed_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_commission_obs_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_commission_obs_fingerprint UNIQUE (workspace_id, observation_fingerprint),
    CONSTRAINT fk_commission_obs_conversion_ws FOREIGN KEY (conversion_id, workspace_id)
        REFERENCES conversions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_obs_offer_ws FOREIGN KEY (offer_id, workspace_id)
        REFERENCES offers (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_obs_campaign_ws FOREIGN KEY (campaign_id, workspace_id)
        REFERENCES campaigns (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_obs_account_ws FOREIGN KEY (network_account_id, workspace_id)
        REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_obs_webhook_ws FOREIGN KEY (source_webhook_event_id, workspace_id)
        REFERENCES webhook_events (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_commission_obs_status CHECK (observed_status IN ('PENDING','APPROVED','REJECTED','REVERSED')),
    CONSTRAINT ck_commission_obs_source CHECK (source_kind IN ('EVENT','SWEEP','PULL','MANUAL')),
    CONSTRAINT ck_commission_obs_fingerprint CHECK (observation_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_commission_obs_metric_date CHECK (
        metric_date = COALESCE(campaign_local_date, (conversion_time AT TIME ZONE 'UTC')::date)),
    CONSTRAINT ck_commission_obs_raw_amount CHECK (raw_amount IS NULL OR raw_amount >= 0),
    CONSTRAINT ck_commission_obs_raw_commission CHECK (raw_commission_amount IS NULL OR raw_commission_amount >= 0),
    CONSTRAINT ck_commission_obs_currency CHECK (raw_currency IS NULL OR raw_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_commission_obs_commission_currency CHECK (raw_commission_currency IS NULL OR raw_commission_currency ~ '^[A-Z]{3}$')
);
CREATE INDEX ix_commission_obs_conv ON commission_platform_observations (workspace_id, conversion_id, created_at);
CREATE INDEX ix_commission_obs_metric_date ON commission_platform_observations (workspace_id, metric_date);
CREATE INDEX ix_commission_obs_recorded ON commission_platform_observations (workspace_id, recorded_at);

CREATE TABLE commission_estimates (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    conversion_id uuid NOT NULL,
    offer_id uuid NOT NULL,
    network_account_id uuid NOT NULL,
    metric_date date NOT NULL,
    rule_id uuid NULL,
    rule_type varchar(30) NULL,
    rule_version varchar(64) NULL,
    rule_snapshot jsonb NULL,
    rule_snapshot_hash char(64) NULL,
    engine_version varchar(20) NOT NULL DEFAULT 'v1',
    base_amount numeric(18,6) NULL,
    base_currency char(3) NULL,
    rate_applied numeric(9,6) NULL,
    estimated_amount numeric(18,6) NOT NULL,
    currency char(3) NOT NULL,
    calculation_snapshot jsonb NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    effective_at timestamptz NOT NULL DEFAULT now(),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_commission_estimates_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_commission_estimates_conversion UNIQUE (workspace_id, conversion_id),
    CONSTRAINT fk_commission_estimates_conversion_ws FOREIGN KEY (conversion_id, workspace_id)
        REFERENCES conversions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_estimates_offer_ws FOREIGN KEY (offer_id, workspace_id)
        REFERENCES offers (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_estimates_account_ws FOREIGN KEY (network_account_id, workspace_id)
        REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_estimates_rule_ws FOREIGN KEY (rule_id, workspace_id)
        REFERENCES commission_rules (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_commission_estimates_amount CHECK (estimated_amount >= 0),
    CONSTRAINT ck_commission_estimates_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_commission_estimates_base_currency CHECK (base_currency IS NULL OR base_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_commission_estimates_status CHECK (status IN ('ACTIVE','SUPERSEDED','DISCARDED')),
    CONSTRAINT ck_commission_estimates_rule_snapshot CHECK (rule_snapshot IS NULL OR pg_column_size(rule_snapshot) <= 8192),
    CONSTRAINT ck_commission_estimates_calc_snapshot CHECK (calculation_snapshot IS NULL OR pg_column_size(calculation_snapshot) <= 4096),
    CONSTRAINT ck_commission_estimates_hash CHECK (rule_snapshot_hash IS NULL OR rule_snapshot_hash ~ '^[0-9a-f]{64}$')
);
CREATE INDEX ix_commission_estimates_offer ON commission_estimates (workspace_id, offer_id, status);
CREATE INDEX ix_commission_estimates_metric_date ON commission_estimates (workspace_id, metric_date, status);

CREATE TABLE commission_transactions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    conversion_id uuid NOT NULL,
    offer_id uuid NOT NULL,
    campaign_id uuid NULL,
    network_account_id uuid NOT NULL,
    entry_type varchar(20) NOT NULL,
    entry_seq int NOT NULL,
    status varchar(20) NOT NULL,
    origin varchar(20) NOT NULL,
    amount numeric(18,6) NOT NULL,
    currency char(3) NOT NULL,
    base_amount numeric(18,6) NULL,
    base_currency char(3) NULL,
    metric_date date NOT NULL,
    occurred_at timestamptz NOT NULL,
    platform_observation_id uuid NULL,
    target_entry_id uuid NULL,
    adjustment_id uuid NULL,
    rule_id uuid NULL,
    rule_type varchar(30) NULL,
    rule_version varchar(64) NULL,
    rule_snapshot jsonb NULL,
    rule_snapshot_hash char(64) NULL,
    engine_version varchar(20) NULL,
    calculation_snapshot jsonb NULL,
    reason_code varchar(60) NULL,
    reason varchar(500) NULL,
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    idempotency_key varchar(200) NULL,
    effective_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_commission_tx_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_commission_tx_seq UNIQUE (workspace_id, conversion_id, entry_seq),
    CONSTRAINT fk_commission_tx_conversion_ws FOREIGN KEY (conversion_id, workspace_id)
        REFERENCES conversions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_tx_offer_ws FOREIGN KEY (offer_id, workspace_id)
        REFERENCES offers (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_tx_campaign_ws FOREIGN KEY (campaign_id, workspace_id)
        REFERENCES campaigns (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_tx_account_ws FOREIGN KEY (network_account_id, workspace_id)
        REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_tx_obs_ws FOREIGN KEY (platform_observation_id, workspace_id)
        REFERENCES commission_platform_observations (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_tx_target_ws FOREIGN KEY (target_entry_id, workspace_id)
        REFERENCES commission_transactions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_tx_rule_ws FOREIGN KEY (rule_id, workspace_id)
        REFERENCES commission_rules (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_commission_tx_type CHECK (entry_type IN ('PLATFORM_COMMISSION','ADJUSTMENT','REVERSAL')),
    CONSTRAINT ck_commission_tx_status CHECK (status IN ('PENDING','APPROVED','REJECTED','POSTED')),
    CONSTRAINT ck_commission_tx_origin CHECK (origin IN ('PLATFORM','MANUAL')),
    CONSTRAINT ck_commission_tx_seq CHECK (entry_seq >= 1),
    CONSTRAINT ck_commission_tx_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_commission_tx_base_currency CHECK (base_currency IS NULL OR base_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_commission_tx_shape CHECK (
        (entry_type = 'PLATFORM_COMMISSION' AND status IN ('PENDING','APPROVED','REJECTED') AND origin = 'PLATFORM'
            AND amount >= 0 AND platform_observation_id IS NOT NULL AND target_entry_id IS NULL AND adjustment_id IS NULL)
        OR (entry_type = 'ADJUSTMENT' AND status = 'POSTED' AND origin = 'MANUAL' AND amount <> 0
            AND target_entry_id IS NOT NULL AND adjustment_id IS NOT NULL AND platform_observation_id IS NULL
            AND reason IS NOT NULL AND created_by IS NOT NULL)
        OR (entry_type = 'REVERSAL' AND status = 'POSTED' AND amount < 0 AND target_entry_id IS NOT NULL
            AND ((origin = 'PLATFORM' AND adjustment_id IS NULL)
                OR (origin = 'MANUAL' AND adjustment_id IS NOT NULL AND reason IS NOT NULL AND created_by IS NOT NULL)))
    ),
    CONSTRAINT ck_commission_tx_snapshot CHECK (rule_snapshot IS NULL OR pg_column_size(rule_snapshot) <= 8192),
    CONSTRAINT ck_commission_tx_calc CHECK (calculation_snapshot IS NULL OR pg_column_size(calculation_snapshot) <= 4096),
    CONSTRAINT ck_commission_tx_hash CHECK (rule_snapshot_hash IS NULL OR rule_snapshot_hash ~ '^[0-9a-f]{64}$')
);
CREATE UNIQUE INDEX uk_commission_tx_obs_type ON commission_transactions (workspace_id, platform_observation_id, entry_type)
    WHERE platform_observation_id IS NOT NULL;
CREATE UNIQUE INDEX uk_commission_tx_adjustment ON commission_transactions (adjustment_id)
    WHERE adjustment_id IS NOT NULL;
CREATE UNIQUE INDEX uk_commission_tx_idem ON commission_transactions (workspace_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_commission_tx_ledger ON commission_transactions (workspace_id, metric_date, entry_type, status);
CREATE INDEX ix_commission_tx_conv ON commission_transactions (workspace_id, conversion_id, entry_seq);
CREATE INDEX ix_commission_tx_entry_created ON commission_transactions (workspace_id, entry_type, created_at);
CREATE INDEX ix_commission_tx_recorded ON commission_transactions (workspace_id, recorded_at);
CREATE INDEX ix_commission_tx_target ON commission_transactions (target_entry_id);
CREATE INDEX ix_commission_tx_adjustment_ref ON commission_transactions (adjustment_id);
CREATE INDEX ix_commission_tx_obs_ref ON commission_transactions (platform_observation_id);

CREATE TABLE commission_adjustments (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    conversion_id uuid NOT NULL,
    target_entry_id uuid NOT NULL,
    kind varchar(20) NOT NULL,
    amount numeric(18,6) NOT NULL,
    currency char(3) NOT NULL,
    reason varchar(500) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'PENDING',
    requested_by uuid NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    requested_at timestamptz NOT NULL DEFAULT now(),
    decided_by uuid NULL REFERENCES users(id) ON DELETE RESTRICT,
    decided_at timestamptz NULL,
    decision_note varchar(500) NULL,
    approved_entry_id uuid NULL,
    idempotency_key varchar(200) NULL,
    effective_at timestamptz NOT NULL DEFAULT now(),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_commission_adj_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT fk_commission_adj_conversion_ws FOREIGN KEY (conversion_id, workspace_id)
        REFERENCES conversions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_adj_target_ws FOREIGN KEY (target_entry_id, workspace_id)
        REFERENCES commission_transactions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_commission_adj_kind CHECK (kind IN ('ADJUSTMENT','REVERSAL')),
    CONSTRAINT ck_commission_adj_amount CHECK (amount <> 0),
    CONSTRAINT ck_commission_adj_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_commission_adj_reason CHECK (length(trim(reason)) >= 10),
    CONSTRAINT ck_commission_adj_status CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED')),
    CONSTRAINT ck_commission_adj_decision CHECK (
        (status = 'PENDING' AND decided_by IS NULL AND decided_at IS NULL AND approved_entry_id IS NULL)
        OR (status = 'APPROVED' AND decided_by IS NOT NULL AND decided_at IS NOT NULL
            AND decided_by <> requested_by AND approved_entry_id IS NOT NULL)
        OR (status = 'REJECTED' AND decided_by IS NOT NULL AND decided_at IS NOT NULL
            AND decided_by <> requested_by AND approved_entry_id IS NULL)
        OR (status = 'CANCELLED' AND decided_by IS NULL AND decided_at IS NULL AND approved_entry_id IS NULL)
    )
);
CREATE UNIQUE INDEX uk_commission_adj_approved_entry ON commission_adjustments (approved_entry_id)
    WHERE approved_entry_id IS NOT NULL;
CREATE UNIQUE INDEX uk_commission_adj_idem ON commission_adjustments (workspace_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_commission_adj_status ON commission_adjustments (workspace_id, status, requested_at);
CREATE INDEX ix_commission_adj_conversion ON commission_adjustments (workspace_id, conversion_id);

ALTER TABLE commission_transactions
    ADD CONSTRAINT fk_commission_tx_adjustment_ws FOREIGN KEY (adjustment_id, workspace_id)
        REFERENCES commission_adjustments (id, workspace_id) ON DELETE RESTRICT;

ALTER TABLE commission_adjustments
    ADD CONSTRAINT fk_commission_adj_approved_entry_ws FOREIGN KEY (approved_entry_id, workspace_id)
        REFERENCES commission_transactions (id, workspace_id) ON DELETE RESTRICT;

CREATE TABLE commission_current_state (
    id uuid PRIMARY KEY,
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    conversion_id uuid NOT NULL,
    offer_id uuid NOT NULL,
    campaign_id uuid NULL,
    network_account_id uuid NOT NULL,
    status varchar(20) NOT NULL,
    amount numeric(18,6) NOT NULL,
    currency char(3) NOT NULL,
    metric_date date NOT NULL,
    occurred_at timestamptz NOT NULL,
    approved_at timestamptz NULL,
    reversed_at timestamptz NULL,
    latest_entry_id uuid NULL,
    latest_platform_entry_id uuid NULL,
    adjustment_approved_amount numeric(18,6) NOT NULL DEFAULT 0,
    reversed_amount numeric(18,6) NOT NULL DEFAULT 0,
    flags jsonb NOT NULL DEFAULT '[]'::jsonb,
    rebuild_version int NOT NULL DEFAULT 1,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_commission_state_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_commission_state_conversion UNIQUE (workspace_id, conversion_id),
    CONSTRAINT fk_commission_state_conversion_ws FOREIGN KEY (conversion_id, workspace_id)
        REFERENCES conversions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_state_offer_ws FOREIGN KEY (offer_id, workspace_id)
        REFERENCES offers (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_state_campaign_ws FOREIGN KEY (campaign_id, workspace_id)
        REFERENCES campaigns (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_state_account_ws FOREIGN KEY (network_account_id, workspace_id)
        REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_state_latest_ws FOREIGN KEY (latest_entry_id, workspace_id)
        REFERENCES commission_transactions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_state_platform_ws FOREIGN KEY (latest_platform_entry_id, workspace_id)
        REFERENCES commission_transactions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_commission_state_status CHECK (status IN ('PENDING','APPROVED','REJECTED','REVERSED')),
    CONSTRAINT ck_commission_state_amount CHECK (amount >= 0),
    CONSTRAINT ck_commission_state_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_commission_state_rebuild CHECK (rebuild_version >= 1)
);
CREATE INDEX ix_commission_state_status ON commission_current_state (workspace_id, status);

CREATE TABLE commission_status_history (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL,
    conversion_id uuid NOT NULL,
    from_status varchar(20) NULL,
    to_status varchar(20) NOT NULL,
    caused_by_entry_id uuid NULL,
    reason_code varchar(60) NULL,
    occurred_at timestamptz NOT NULL,
    effective_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_commission_status_hist_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT fk_commission_status_hist_conv_ws FOREIGN KEY (conversion_id, workspace_id)
        REFERENCES conversions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_status_hist_entry_ws FOREIGN KEY (caused_by_entry_id, workspace_id)
        REFERENCES commission_transactions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_commission_status_hist_from CHECK (from_status IS NULL OR from_status IN ('PENDING','APPROVED','REJECTED','REVERSED')),
    CONSTRAINT ck_commission_status_hist_to CHECK (to_status IN ('PENDING','APPROVED','REJECTED','REVERSED'))
);
CREATE INDEX ix_commission_status_hist_conv ON commission_status_history (workspace_id, conversion_id, created_at);
CREATE INDEX ix_commission_status_hist_recorded ON commission_status_history (workspace_id, recorded_at);

CREATE TABLE settlements (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    network_account_id uuid NOT NULL,
    currency char(3) NOT NULL,
    period_start date NOT NULL,
    period_end date NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'DRAFT',
    expected_amount numeric(18,6) NOT NULL DEFAULT 0,
    transaction_count int NOT NULL DEFAULT 0,
    platform_reported_amount numeric(18,6) NULL,
    paid_amount numeric(18,6) NOT NULL DEFAULT 0,
    external_settlement_id varchar(255) NULL,
    expected_payout_date date NULL,
    opened_at timestamptz NULL,
    closed_at timestamptz NULL,
    voided_at timestamptz NULL,
    void_reason varchar(200) NULL,
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    effective_at timestamptz NOT NULL DEFAULT now(),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_settlements_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT fk_settlements_account_ws FOREIGN KEY (network_account_id, workspace_id)
        REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_settlements_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_settlements_status CHECK (status IN ('DRAFT','OPEN','PARTIALLY_PAID','PAID','CLOSED','VOIDED')),
    CONSTRAINT ck_settlements_period CHECK (period_end >= period_start),
    CONSTRAINT ck_settlements_amounts CHECK (expected_amount >= 0 AND paid_amount >= 0
        AND paid_amount <= expected_amount AND (platform_reported_amount IS NULL OR platform_reported_amount >= 0)),
    CONSTRAINT ck_settlements_count CHECK (transaction_count >= 0),
    CONSTRAINT ck_settlements_state_shape CHECK (
        (status = 'DRAFT' AND opened_at IS NULL AND closed_at IS NULL AND voided_at IS NULL)
        OR (status IN ('OPEN','PARTIALLY_PAID','PAID') AND opened_at IS NOT NULL AND closed_at IS NULL AND voided_at IS NULL)
        OR (status = 'CLOSED' AND opened_at IS NOT NULL AND closed_at IS NOT NULL AND voided_at IS NULL)
        OR (status = 'VOIDED' AND voided_at IS NOT NULL)
    )
);
CREATE UNIQUE INDEX uk_settlement_period ON settlements (workspace_id, network_account_id, currency, period_start, period_end)
    WHERE status <> 'VOIDED';
CREATE UNIQUE INDEX uk_settlement_external ON settlements (workspace_id, network_account_id, external_settlement_id)
    WHERE external_settlement_id IS NOT NULL AND status <> 'VOIDED';
CREATE INDEX ix_settlements_status ON settlements (workspace_id, status);
CREATE INDEX ix_settlements_period ON settlements (workspace_id, network_account_id, period_start);

CREATE TABLE settlement_items (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL,
    settlement_id uuid NOT NULL,
    entry_id uuid NOT NULL,
    amount_snapshot numeric(18,6) NOT NULL,
    currency char(3) NOT NULL,
    metric_date date NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    effective_at timestamptz NOT NULL DEFAULT now(),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    voided_at timestamptz NULL,
    CONSTRAINT uk_settlement_items_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_settlement_items_settlement_entry UNIQUE (settlement_id, entry_id),
    CONSTRAINT fk_settlement_items_settlement_ws FOREIGN KEY (settlement_id, workspace_id)
        REFERENCES settlements (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_settlement_items_entry_ws FOREIGN KEY (entry_id, workspace_id)
        REFERENCES commission_transactions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_settlement_items_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_settlement_items_status CHECK (
        (status = 'ACTIVE' AND voided_at IS NULL) OR (status = 'VOIDED' AND voided_at IS NOT NULL))
);
CREATE UNIQUE INDEX uk_settlement_item_active ON settlement_items (entry_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_settlement_items_settlement ON settlement_items (settlement_id, status);
CREATE INDEX ix_settlement_items_entry ON settlement_items (workspace_id, entry_id);

CREATE TABLE settlement_status_history (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    settlement_id uuid NOT NULL,
    workspace_id uuid NOT NULL,
    from_status varchar(20) NOT NULL,
    to_status varchar(20) NOT NULL,
    reason varchar(200) NULL,
    actor_user_id uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    occurred_at timestamptz NOT NULL,
    effective_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_settlement_status_hist_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT fk_settlement_status_hist_settlement_ws FOREIGN KEY (settlement_id, workspace_id)
        REFERENCES settlements (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_settlement_status_hist_from CHECK (from_status IN ('DRAFT','OPEN','PARTIALLY_PAID','PAID','CLOSED','VOIDED')),
    CONSTRAINT ck_settlement_status_hist_to CHECK (to_status IN ('DRAFT','OPEN','PARTIALLY_PAID','PAID','CLOSED','VOIDED'))
);
CREATE INDEX ix_settlement_status_hist_settlement ON settlement_status_history (settlement_id, created_at);
CREATE INDEX ix_settlement_status_hist_recorded ON settlement_status_history (workspace_id, recorded_at);

CREATE TABLE payout_records (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL,
    settlement_id uuid NULL,
    network_account_id uuid NOT NULL,
    amount numeric(18,6) NOT NULL,
    currency char(3) NOT NULL,
    paid_at timestamptz NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'RECORDED',
    voided_at timestamptz NULL,
    void_reason varchar(200) NULL,
    external_payout_id varchar(255) NULL,
    method varchar(30) NULL,
    reference varchar(255) NULL,
    note varchar(500) NULL,
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    effective_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_payout_records_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT fk_payout_records_settlement_ws FOREIGN KEY (settlement_id, workspace_id)
        REFERENCES settlements (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_payout_records_account_ws FOREIGN KEY (network_account_id, workspace_id)
        REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_payout_records_amount CHECK (amount > 0),
    CONSTRAINT ck_payout_records_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_payout_records_method CHECK (method IS NULL OR method IN ('BANK','PAYPAL','WIRE','OTHER')),
    CONSTRAINT ck_payout_records_status_shape CHECK (
        (status = 'RECORDED' AND voided_at IS NULL AND void_reason IS NULL)
        OR (status = 'VOIDED' AND voided_at IS NOT NULL))
);
CREATE UNIQUE INDEX uk_payout_external ON payout_records (workspace_id, network_account_id, external_payout_id)
    WHERE external_payout_id IS NOT NULL AND status = 'RECORDED';
CREATE INDEX ix_payout_records_paid ON payout_records (workspace_id, paid_at);
CREATE INDEX ix_payout_records_settlement ON payout_records (settlement_id);
CREATE INDEX ix_payout_records_recorded ON payout_records (workspace_id, recorded_at);

CREATE TABLE payout_status_history (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL,
    payout_id uuid NOT NULL,
    from_status varchar(20) NOT NULL,
    to_status varchar(20) NOT NULL,
    reason varchar(200) NULL,
    actor_user_id uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    occurred_at timestamptz NOT NULL,
    effective_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_payout_status_hist_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT fk_payout_status_hist_payout_ws FOREIGN KEY (payout_id, workspace_id)
        REFERENCES payout_records (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_payout_status_hist_from CHECK (from_status IN ('RECORDED','VOIDED')),
    CONSTRAINT ck_payout_status_hist_to CHECK (to_status IN ('RECORDED','VOIDED'))
);
CREATE INDEX ix_payout_status_hist_payout ON payout_status_history (payout_id, created_at);
CREATE INDEX ix_payout_status_hist_recorded ON payout_status_history (workspace_id, recorded_at);

CREATE TABLE commission_reconciliation_runs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    run_type varchar(20) NOT NULL,
    window_start date NULL,
    window_end date NULL,
    period_start date NULL,
    period_end date NULL,
    as_of timestamptz NOT NULL,
    status varchar(20) NOT NULL,
    record_count int NOT NULL DEFAULT 0,
    mismatch_count int NOT NULL DEFAULT 0,
    error_summary varchar(500) NULL,
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    started_at timestamptz NOT NULL,
    finished_at timestamptz NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_commission_recon_runs_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT ck_commission_recon_runs_type CHECK (run_type IN ('RECONCILIATION','LEDGER_RECALC')),
    CONSTRAINT ck_commission_recon_runs_status CHECK (status IN ('RUNNING','COMPLETED','FAILED')),
    CONSTRAINT ck_commission_recon_runs_counts CHECK (record_count >= 0 AND mismatch_count >= 0),
    CONSTRAINT ck_commission_recon_runs_period CHECK (period_start IS NULL OR period_end IS NULL OR period_end >= period_start)
);
CREATE INDEX ix_commission_recon_runs_ws ON commission_reconciliation_runs (workspace_id, started_at DESC);

CREATE TABLE commission_reconciliation_records (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    network_account_id uuid NOT NULL,
    settlement_id uuid NULL,
    currency char(3) NOT NULL,
    period_start date NOT NULL,
    period_end date NOT NULL,
    comparison_scope varchar(20) NOT NULL,
    check_type varchar(30) NOT NULL,
    expected_amount numeric(18,6) NOT NULL,
    expected_transaction_count int NOT NULL,
    actual_amount numeric(18,6) NOT NULL,
    actual_transaction_count int NULL,
    difference_amount numeric(18,6) NOT NULL,
    difference_details jsonb NULL,
    external_settlement_id varchar(255) NULL,
    status varchar(20) NOT NULL,
    resolution_note varchar(500) NULL,
    resolved_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    resolved_at timestamptz NULL,
    run_id uuid NULL,
    as_of timestamptz NOT NULL,
    effective_at timestamptz NOT NULL DEFAULT now(),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    created_by uuid NULL REFERENCES users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_commission_recon_record_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT uk_commission_recon_record_key UNIQUE (workspace_id, network_account_id, currency, period_start, period_end, comparison_scope, as_of),
    CONSTRAINT fk_commission_recon_record_account_ws FOREIGN KEY (network_account_id, workspace_id)
        REFERENCES network_accounts (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_recon_record_settlement_ws FOREIGN KEY (settlement_id, workspace_id)
        REFERENCES settlements (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_commission_recon_record_run_ws FOREIGN KEY (run_id, workspace_id)
        REFERENCES commission_reconciliation_runs (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_commission_recon_record_scope CHECK (comparison_scope IN ('SETTLEMENT','LEDGER')),
    CONSTRAINT ck_commission_recon_record_check_type CHECK (check_type IN ('PLATFORM_VS_INTERNAL')),
    CONSTRAINT ck_commission_recon_record_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_commission_recon_record_period CHECK (period_end >= period_start),
    CONSTRAINT ck_commission_recon_record_status CHECK (status IN ('MATCHED','MISMATCH','RESOLVED','IGNORED')),
    CONSTRAINT ck_commission_recon_record_resolution CHECK (
        (status IN ('MATCHED','MISMATCH') AND resolved_by IS NULL AND resolved_at IS NULL)
        OR (status IN ('RESOLVED','IGNORED') AND resolved_by IS NOT NULL AND resolved_at IS NOT NULL)),
    CONSTRAINT ck_commission_recon_record_details CHECK (difference_details IS NULL OR pg_column_size(difference_details) <= 8192)
);
CREATE INDEX ix_commission_recon_record_ws ON commission_reconciliation_records (workspace_id, period_start);
