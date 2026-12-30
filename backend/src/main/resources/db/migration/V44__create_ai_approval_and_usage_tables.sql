-- ============================================================
-- V44: Phase 4.8 AI Agent Platform - global approval + model usage/pricing
-- agent_approvals (global approval form, P0-05 §3.2) / model_usage_records (P1-07) /
-- model_pricing (global reference; X-02 -> 4.8 owns it, 4.12 reads only)
-- agent_approvals.decision_id FK is added in V45 once ai_decisions exists.
-- ============================================================

-- ------------------------------------------------------------
-- agent_approvals (global approval form; Decision/Action level, one-time, expiring)
-- Legacy tool-call level columns step_id/tool_code are kept nullable for
-- audit continuity; Run-time tool-calls are READ/PREPARE only (P0-05), so the
-- primary binding is decision_id / action_request_id.
-- Self-approval (approver = actor/requester) is enforced by the service and is
-- deliberately not a CHECK constraint (single-OWNER break-glass is still an
-- open policy question P-Q3).
-- ------------------------------------------------------------
CREATE TABLE agent_approvals (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    decision_id uuid NULL,
    action_request_id varchar(80) NULL,
    action_type varchar(80) NOT NULL,
    tool_code varchar(100) NULL,
    operation_class varchar(20) NOT NULL,
    actor_user_id uuid NOT NULL REFERENCES users(id),
    requested_by uuid NULL REFERENCES users(id),
    target_resource_type varchar(40) NOT NULL,
    target_resource_id uuid NULL,
    target_scope jsonb NULL,
    target_baseline jsonb NULL,
    payload jsonb NOT NULL,
    payload_digest char(64) NOT NULL,
    payload_schema_version varchar(20) NOT NULL,
    budget_impact_amount numeric(18,6) NULL,
    budget_impact_currency char(3) NULL,
    budget_impact_period varchar(20) NULL,
    policy_version varchar(20) NOT NULL,
    risk_level varchar(10) NOT NULL,
    requires_approval boolean NOT NULL DEFAULT true,
    status varchar(20) NOT NULL DEFAULT 'PENDING',
    approver_user_id uuid NULL REFERENCES users(id),
    decided_at timestamptz NULL,
    decision_comment varchar(500) NULL,
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz NULL,
    consumed_execution_ref varchar(120) NULL,
    approval_preview jsonb NULL,
    step_id uuid NULL REFERENCES agent_run_steps(id) ON DELETE RESTRICT,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_agent_approvals_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT ck_agent_approvals_binding CHECK (
        decision_id IS NOT NULL OR action_request_id IS NOT NULL
    ),
    CONSTRAINT ck_agent_approvals_action_type CHECK (action_type ~ '^[a-z][a-z0-9_.]*$'),
    CONSTRAINT ck_agent_approvals_operation_class CHECK (operation_class IN (
        'READ', 'PREPARE', 'LOW_RISK_WRITE', 'HIGH_RISK_WRITE', 'FINANCIAL_ACTION'
    )),
    CONSTRAINT ck_agent_approvals_risk CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_agent_approvals_status CHECK (status IN (
        'PENDING', 'APPROVED', 'REJECTED', 'EXPIRED', 'CANCELLED', 'CONSUMED'
    )),
    CONSTRAINT ck_agent_approvals_digest CHECK (payload_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_agent_approvals_budget_currency CHECK (
        budget_impact_currency IS NULL OR budget_impact_currency ~ '^[A-Z]{3}$'
    ),
    CONSTRAINT ck_agent_approvals_consumed CHECK (
        (status = 'CONSUMED') = (consumed_at IS NOT NULL)
    )
);

CREATE UNIQUE INDEX uk_agent_approvals_decision_pending
    ON agent_approvals (decision_id) WHERE status = 'PENDING' AND decision_id IS NOT NULL;
CREATE UNIQUE INDEX uk_agent_approvals_step_pending
    ON agent_approvals (step_id) WHERE status = 'PENDING' AND step_id IS NOT NULL;
CREATE UNIQUE INDEX uk_agent_approvals_consumed_ref
    ON agent_approvals (consumed_execution_ref) WHERE consumed_execution_ref IS NOT NULL;
CREATE INDEX ix_agent_approvals_ws_status_expires ON agent_approvals (workspace_id, status, expires_at);
CREATE INDEX ix_agent_approvals_action_type ON agent_approvals (action_type);

-- ------------------------------------------------------------
-- model_usage_records (append-only usage ledger; P1-07 adds cached/reasoning tokens)
-- ------------------------------------------------------------
CREATE TABLE model_usage_records (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    task_id uuid NOT NULL,
    run_id uuid NOT NULL,
    step_id uuid NULL REFERENCES agent_run_steps(id) ON DELETE RESTRICT,
    provider varchar(40) NOT NULL,
    model varchar(80) NOT NULL,
    request_id varchar(120) NULL,
    prompt_tokens int NOT NULL DEFAULT 0,
    completion_tokens int NOT NULL DEFAULT 0,
    total_tokens int NOT NULL DEFAULT 0,
    cached_input_tokens int NULL,
    reasoning_tokens int NULL,
    cost_amount numeric(18,6) NOT NULL DEFAULT 0,
    cost_currency char(3) NOT NULL,
    pricing_version varchar(40) NOT NULL,
    latency_ms int NULL,
    status varchar(20) NOT NULL,
    error_code varchar(60) NULL,
    occurred_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_model_usage_records_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_model_usage_records_run_workspace
        FOREIGN KEY (run_id, workspace_id) REFERENCES agent_runs (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_model_usage_records_task_workspace
        FOREIGN KEY (task_id, workspace_id) REFERENCES agent_tasks (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_model_usage_records_tokens CHECK (
        prompt_tokens >= 0 AND completion_tokens >= 0 AND total_tokens >= 0
        AND (cached_input_tokens IS NULL OR cached_input_tokens >= 0)
        AND (reasoning_tokens IS NULL OR reasoning_tokens >= 0)
    ),
    CONSTRAINT ck_model_usage_records_cost CHECK (cost_amount >= 0),
    CONSTRAINT ck_model_usage_records_currency CHECK (cost_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_model_usage_records_status CHECK (status IN ('SUCCESS', 'FAILED')),
    CONSTRAINT ck_model_usage_records_latency CHECK (latency_ms IS NULL OR latency_ms >= 0)
);

CREATE INDEX ix_model_usage_records_ws_occurred ON model_usage_records (workspace_id, occurred_at DESC);
CREATE INDEX ix_model_usage_records_run ON model_usage_records (run_id);
CREATE INDEX ix_model_usage_records_provider_request ON model_usage_records (provider, request_id);

-- ------------------------------------------------------------
-- model_pricing (global reference table; v1 seeds are added later when the
-- provider/model/price decision (Q4/Q14) is finalized - table stays empty now)
-- ------------------------------------------------------------
CREATE TABLE model_pricing (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    provider varchar(40) NOT NULL,
    model varchar(80) NOT NULL,
    input_per_1k numeric(18,6) NOT NULL,
    output_per_1k numeric(18,6) NOT NULL,
    currency char(3) NOT NULL,
    effective_from date NOT NULL,
    pricing_version varchar(40) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_model_pricing_provider_model_from UNIQUE (provider, model, effective_from),
    CONSTRAINT ck_model_pricing_input CHECK (input_per_1k >= 0),
    CONSTRAINT ck_model_pricing_output CHECK (output_per_1k >= 0),
    CONSTRAINT ck_model_pricing_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_model_pricing_version CHECK (length(trim(pricing_version)) > 0)
);
