-- ============================================================
-- V45: Phase 4.8 AI Agent Platform - Decision domain + action policy registry
-- action_policies / ai_decisions / ai_decision_events / ai_decision_evaluations
-- plus the agent_approvals.decision_id FK (added after ai_decisions exists to
-- break the approvals <-> decisions reference cycle).
-- Design: 2026-12-30_全局_AI决策与评估模型.md §4 and 2026-12-30_全局_审批与执行政策.md §2.3/§3.2.
-- ============================================================

-- ------------------------------------------------------------
-- action_policies (global registry; five operation classes; versioned; seeded in V46)
-- ------------------------------------------------------------
CREATE TABLE action_policies (
    action_type varchar(80) PRIMARY KEY,
    module varchar(20) NOT NULL,
    operation_class varchar(20) NOT NULL,
    requires_approval boolean NOT NULL,
    approver_roles jsonb NOT NULL DEFAULT '["OWNER", "ADMIN"]'::jsonb,
    financial boolean NOT NULL DEFAULT false,
    budget_implied boolean NOT NULL DEFAULT false,
    max_autonomy jsonb NULL,
    requires_budget_check boolean NOT NULL DEFAULT false,
    reversible boolean NOT NULL DEFAULT true,
    tool_code varchar(100) NULL,
    policy_version varchar(20) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    description varchar(500) NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_action_policies_action_type CHECK (action_type ~ '^[a-z][a-z0-9_.]*$'),
    CONSTRAINT ck_action_policies_module CHECK (module IN (
        '4.3', '4.4', '4.5', '4.7', '4.8', '4.9', '4.11', '4.12', 'OTHER'
    )),
    CONSTRAINT ck_action_policies_class CHECK (operation_class IN (
        'READ', 'PREPARE', 'LOW_RISK_WRITE', 'HIGH_RISK_WRITE', 'FINANCIAL_ACTION'
    )),
    CONSTRAINT ck_action_policies_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_action_policies_financial CHECK (
        operation_class <> 'FINANCIAL_ACTION' OR financial
    )
);

-- ------------------------------------------------------------
-- ai_decisions (Decision main table; 16 review fields + server fields)
-- Immutable after creation: input_snapshot / analysis_summary / proposed_action /
-- expected_impact / confidence / action_payload_digest / objective.
-- target_resource_type/id are server-derived from proposed_action (used for
-- list filtering; never taken from the model directly).
-- ------------------------------------------------------------
CREATE TABLE ai_decisions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    agent_id uuid NULL,
    agent_version_id uuid NULL,
    agent_task_id uuid NULL,
    agent_run_id uuid NULL,
    origin varchar(10) NOT NULL DEFAULT 'AI',
    objective varchar(500) NOT NULL,
    input_snapshot jsonb NOT NULL,
    analysis_summary text NULL,
    proposed_action jsonb NOT NULL,
    expected_impact jsonb NULL,
    risk_level varchar(10) NOT NULL,
    operation_class varchar(20) NOT NULL,
    confidence numeric(4,3) NULL,
    approval_requirement varchar(20) NOT NULL,
    approval_status varchar(20) NOT NULL DEFAULT 'NOT_REQUIRED',
    approval_id uuid NULL,
    execution_status varchar(20) NOT NULL DEFAULT 'NOT_STARTED',
    execution_id uuid NULL,
    execution_ref varchar(120) NULL,
    execution_result jsonb NULL,
    verified_at timestamptz NULL,
    verification_result varchar(20) NULL,
    actual_performance jsonb NULL,
    evaluation_result jsonb NULL,
    status varchar(20) NOT NULL,
    action_payload_digest char(64) NOT NULL,
    policy_version varchar(20) NOT NULL,
    actor_user_id uuid NOT NULL REFERENCES users(id),
    dedupe_key char(64) NOT NULL,
    superseded_by_decision_id uuid NULL,
    evaluation_due_at timestamptz NULL,
    target_resource_type varchar(40) NULL,
    target_resource_id uuid NULL,
    created_by uuid NOT NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_ai_decisions_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_ai_decisions_ws_dedupe UNIQUE (workspace_id, dedupe_key),
    CONSTRAINT fk_ai_decisions_agent_workspace
        FOREIGN KEY (agent_id, workspace_id) REFERENCES agents (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_ai_decisions_version_workspace
        FOREIGN KEY (agent_version_id, workspace_id) REFERENCES agent_versions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_ai_decisions_task_workspace
        FOREIGN KEY (agent_task_id, workspace_id) REFERENCES agent_tasks (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_ai_decisions_run_workspace
        FOREIGN KEY (agent_run_id, workspace_id) REFERENCES agent_runs (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_ai_decisions_approval_workspace
        FOREIGN KEY (approval_id, workspace_id) REFERENCES agent_approvals (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_ai_decisions_superseded_workspace
        FOREIGN KEY (superseded_by_decision_id, workspace_id) REFERENCES ai_decisions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_ai_decisions_origin CHECK (origin IN ('AI', 'HUMAN', 'SYSTEM')),
    CONSTRAINT ck_ai_decisions_ai_origin CHECK (
        origin <> 'AI'
        OR (agent_id IS NOT NULL AND agent_version_id IS NOT NULL
            AND agent_task_id IS NOT NULL AND agent_run_id IS NOT NULL)
    ),
    CONSTRAINT ck_ai_decisions_objective CHECK (length(trim(objective)) > 0),
    CONSTRAINT ck_ai_decisions_risk CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_ai_decisions_class CHECK (operation_class IN (
        'READ', 'PREPARE', 'LOW_RISK_WRITE', 'HIGH_RISK_WRITE', 'FINANCIAL_ACTION'
    )),
    CONSTRAINT ck_ai_decisions_confidence CHECK (confidence IS NULL OR (confidence >= 0 AND confidence <= 1)),
    CONSTRAINT ck_ai_decisions_approval_requirement CHECK (approval_requirement IN ('NONE', 'REQUIRED')),
    CONSTRAINT ck_ai_decisions_approval_status CHECK (approval_status IN (
        'NOT_REQUIRED', 'PENDING', 'APPROVED', 'REJECTED', 'EXPIRED', 'CANCELLED'
    )),
    CONSTRAINT ck_ai_decisions_execution_status CHECK (execution_status IN (
        'NOT_STARTED', 'EXECUTING', 'SUCCEEDED', 'FAILED', 'CANCELLED'
    )),
    CONSTRAINT ck_ai_decisions_verification CHECK (
        verification_result IS NULL OR verification_result IN ('VERIFIED', 'VERIFY_FAILED')
    ),
    CONSTRAINT ck_ai_decisions_status CHECK (status IN (
        'PROPOSED', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'EXPIRED', 'CANCELLED',
        'EXECUTING', 'EXECUTED', 'EXECUTION_FAILED', 'VERIFIED', 'VERIFY_FAILED',
        'EVALUATED', 'SUPERSEDED'
    )),
    CONSTRAINT ck_ai_decisions_digest CHECK (action_payload_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_ai_decisions_dedupe CHECK (dedupe_key ~ '^[0-9a-f]{64}$')
);

CREATE UNIQUE INDEX uk_ai_decisions_execution_ref
    ON ai_decisions (execution_ref) WHERE execution_ref IS NOT NULL;
CREATE INDEX ix_ai_decisions_ws_status_created
    ON ai_decisions (workspace_id, status, created_at DESC);
CREATE INDEX ix_ai_decisions_ws_agent_created
    ON ai_decisions (workspace_id, agent_id, created_at DESC);
CREATE INDEX ix_ai_decisions_ws_target
    ON ai_decisions (workspace_id, target_resource_type, target_resource_id);
CREATE INDEX ix_ai_decisions_ws_eval_due
    ON ai_decisions (workspace_id, evaluation_due_at) WHERE status = 'VERIFIED';

-- ------------------------------------------------------------
-- ai_decision_events (append-only business history; != audit_logs != run steps)
-- ------------------------------------------------------------
CREATE TABLE ai_decision_events (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    decision_id uuid NOT NULL,
    event_type varchar(40) NOT NULL,
    from_status varchar(20) NULL,
    to_status varchar(20) NULL,
    actor_type varchar(10) NOT NULL,
    actor_id uuid NULL,
    detail jsonb NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_ai_decision_events_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_ai_decision_events_decision_workspace
        FOREIGN KEY (decision_id, workspace_id) REFERENCES ai_decisions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_ai_decision_events_type CHECK (event_type IN (
        'CREATED', 'POLICY_REJECTED', 'APPROVAL_REQUESTED', 'APPROVAL_APPROVED',
        'APPROVAL_REJECTED', 'APPROVAL_EXPIRED', 'CANCELLED', 'SUPERSEDED',
        'EXECUTION_STARTED', 'EXECUTION_SUCCEEDED', 'EXECUTION_FAILED', 'RECHECK_FAILED',
        'VERIFIED', 'VERIFY_FAILED', 'EVALUATED', 'COMMENT'
    )),
    CONSTRAINT ck_ai_decision_events_actor_type CHECK (actor_type IN ('USER', 'SYSTEM', 'AGENT'))
);

CREATE INDEX ix_ai_decision_events_decision_created ON ai_decision_events (decision_id, created_at);
CREATE INDEX ix_ai_decision_events_ws_type_created
    ON ai_decision_events (workspace_id, event_type, created_at);

-- ------------------------------------------------------------
-- ai_decision_evaluations (append-only, multiple rounds)
-- ------------------------------------------------------------
CREATE TABLE ai_decision_evaluations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    decision_id uuid NOT NULL,
    evaluation_type varchar(20) NOT NULL,
    status varchar(20) NOT NULL,
    evaluation_method varchar(40) NOT NULL,
    method_version varchar(20) NOT NULL,
    window_from date NOT NULL,
    window_to date NOT NULL,
    baseline jsonb NULL,
    actual_performance jsonb NOT NULL,
    evaluation_result jsonb NOT NULL,
    data_refs jsonb NULL,
    evaluated_by uuid NULL REFERENCES users(id),
    evaluated_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_ai_decision_evaluations_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_ai_decision_evaluations_decision_workspace
        FOREIGN KEY (decision_id, workspace_id) REFERENCES ai_decisions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_ai_decision_evaluations_type CHECK (
        evaluation_type IN ('INITIAL', 'FOLLOW_UP', 'HUMAN_OVERRIDE')
    ),
    CONSTRAINT ck_ai_decision_evaluations_status CHECK (
        status IN ('EVALUATED', 'INCONCLUSIVE', 'PENDING_DATA', 'FAILED')
    ),
    CONSTRAINT ck_ai_decision_evaluations_window CHECK (window_to >= window_from)
);

CREATE INDEX ix_ai_decision_evaluations_decision
    ON ai_decision_evaluations (workspace_id, decision_id, evaluated_at DESC);
CREATE INDEX ix_ai_decision_evaluations_status ON ai_decision_evaluations (workspace_id, status);

-- ------------------------------------------------------------
-- Close the approval <-> decision reference cycle (composite, tenant-safe).
-- ------------------------------------------------------------
ALTER TABLE agent_approvals
    ADD CONSTRAINT fk_agent_approvals_decision_workspace
    FOREIGN KEY (decision_id, workspace_id) REFERENCES ai_decisions (id, workspace_id)
    ON DELETE RESTRICT;
