-- ============================================================
-- V43: Phase 4.8 AI Agent Platform - core agent tables
-- agents / agent_versions / agent_tools / agent_version_tools / prompt_versions /
-- agent_tasks / agent_runs / agent_run_steps / agent_task_outbox
-- Design: 2026-12-29_4.8_AI_Agent_Platform_设计_v1.md §3.3 (v1 + 2026-12-30 P0-04/P0-05/P1-07)
-- Tenant standard: tenant tables carry workspace_id NOT NULL + UNIQUE (id, workspace_id)
-- + composite FKs; agent_tools is a global reference table (no workspace_id).
-- ============================================================

-- ------------------------------------------------------------
-- agent_tools (global registry; seeded in V46, no management API in v1)
-- ------------------------------------------------------------
CREATE TABLE agent_tools (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code varchar(100) NOT NULL,
    name varchar(160) NOT NULL,
    description text NULL,
    risk_level varchar(10) NOT NULL,
    side_effect varchar(10) NOT NULL,
    requires_approval boolean NOT NULL DEFAULT false,
    input_schema jsonb NOT NULL,
    output_schema jsonb NULL,
    handler_key varchar(120) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_agent_tools_code UNIQUE (code),
    CONSTRAINT uk_agent_tools_handler_key UNIQUE (handler_key),
    CONSTRAINT ck_agent_tools_code CHECK (code ~ '^[a-z][a-z0-9_.]*$'),
    CONSTRAINT ck_agent_tools_name CHECK (length(trim(name)) > 0),
    CONSTRAINT ck_agent_tools_risk CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH')),
    CONSTRAINT ck_agent_tools_side_effect CHECK (side_effect IN ('READ', 'WRITE')),
    CONSTRAINT ck_agent_tools_requires_approval CHECK (
        side_effect <> 'WRITE' OR risk_level <> 'HIGH' OR requires_approval
    ),
    CONSTRAINT ck_agent_tools_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

-- ------------------------------------------------------------
-- prompt_versions (immutable once PUBLISHED; workspace_id NULL = system built-in)
-- Tenant standard exception G2: hybrid system/tenant table; NULL row is global.
-- ------------------------------------------------------------
CREATE TABLE prompt_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    code varchar(80) NOT NULL,
    version int NOT NULL,
    name varchar(160) NULL,
    content text NOT NULL,
    variables jsonb NOT NULL DEFAULT '[]'::jsonb,
    content_hash char(64) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'DRAFT',
    created_by uuid NOT NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz NULL,
    published_by uuid NULL REFERENCES users(id),
    CONSTRAINT uk_prompt_versions_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_prompt_versions_ws_code_version
        UNIQUE NULLS NOT DISTINCT (workspace_id, code, version),
    CONSTRAINT ck_prompt_versions_code CHECK (code ~ '^[a-z][a-z0-9_-]*$'),
    CONSTRAINT ck_prompt_versions_version CHECK (version >= 1),
    CONSTRAINT ck_prompt_versions_content CHECK (length(content) <= 65536),
    CONSTRAINT ck_prompt_versions_hash CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_prompt_versions_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED'))
);

CREATE INDEX ix_prompt_versions_ws_code_status
    ON prompt_versions (workspace_id, code, status);

-- ------------------------------------------------------------
-- agents (workspace-level definition)
-- ------------------------------------------------------------
CREATE TABLE agents (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    code varchar(64) NOT NULL,
    name varchar(160) NOT NULL,
    description text NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    created_by uuid NOT NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_agents_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_agents_ws_code UNIQUE (workspace_id, code),
    CONSTRAINT ck_agents_code CHECK (code ~ '^[a-z][a-z0-9_-]*$'),
    CONSTRAINT ck_agents_name CHECK (length(trim(name)) > 0),
    CONSTRAINT ck_agents_description CHECK (description IS NULL OR length(description) <= 2000),
    CONSTRAINT ck_agents_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE INDEX ix_agents_ws_created ON agents (workspace_id, created_at);

-- ------------------------------------------------------------
-- agent_versions (immutable once PUBLISHED; task pins a version)
-- prompt_version_id stays a single-column FK on purpose: prompt_versions may be
-- global (workspace_id NULL), so the same-workspace-or-global rule is enforced
-- at publish time by the application service (documented in the design checklist).
-- ------------------------------------------------------------
CREATE TABLE agent_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    agent_id uuid NOT NULL,
    version int NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'DRAFT',
    prompt_version_id uuid NOT NULL REFERENCES prompt_versions(id) ON DELETE RESTRICT,
    model varchar(80) NOT NULL,
    model_params jsonb NOT NULL DEFAULT '{}'::jsonb,
    input_schema jsonb NULL,
    output_schema jsonb NOT NULL,
    timeout_seconds int NOT NULL DEFAULT 600,
    max_tokens bigint NULL,
    max_cost numeric(18,6) NULL,
    published_at timestamptz NULL,
    published_by uuid NULL REFERENCES users(id),
    created_by uuid NOT NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_agent_versions_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_agent_versions_id_agent UNIQUE (id, agent_id),
    CONSTRAINT uk_agent_versions_agent_version UNIQUE (agent_id, version),
    CONSTRAINT fk_agent_versions_agent_workspace
        FOREIGN KEY (agent_id, workspace_id) REFERENCES agents (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_agent_versions_version CHECK (version >= 1),
    CONSTRAINT ck_agent_versions_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
    CONSTRAINT ck_agent_versions_model CHECK (length(trim(model)) > 0),
    CONSTRAINT ck_agent_versions_timeout CHECK (timeout_seconds BETWEEN 30 AND 3600),
    CONSTRAINT ck_agent_versions_max_tokens CHECK (max_tokens IS NULL OR max_tokens > 0),
    CONSTRAINT ck_agent_versions_max_cost CHECK (max_cost IS NULL OR max_cost >= 0)
);

CREATE INDEX ix_agent_versions_ws_agent ON agent_versions (workspace_id, agent_id);
CREATE INDEX ix_agent_versions_agent_status ON agent_versions (agent_id, status);

-- ------------------------------------------------------------
-- agent_version_tools (version-level tool whitelist)
-- ------------------------------------------------------------
CREATE TABLE agent_version_tools (
    agent_version_id uuid NOT NULL,
    tool_id uuid NOT NULL REFERENCES agent_tools(id) ON DELETE RESTRICT,
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    config jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (agent_version_id, tool_id),
    CONSTRAINT fk_agent_version_tools_version_workspace
        FOREIGN KEY (agent_version_id, workspace_id) REFERENCES agent_versions (id, workspace_id)
        ON DELETE CASCADE
);

CREATE INDEX ix_agent_version_tools_tool ON agent_version_tools (tool_id);
CREATE INDEX ix_agent_version_tools_ws ON agent_version_tools (workspace_id);

-- ------------------------------------------------------------
-- agent_tasks (core; task pins agent_version_id)
-- ------------------------------------------------------------
CREATE TABLE agent_tasks (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    agent_id uuid NOT NULL,
    agent_version_id uuid NOT NULL,
    title varchar(200) NULL,
    input jsonb NOT NULL DEFAULT '{}'::jsonb,
    context jsonb NOT NULL DEFAULT '{}'::jsonb,
    input_hash char(64) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'QUEUED',
    priority smallint NOT NULL DEFAULT 0,
    requested_by uuid NOT NULL REFERENCES users(id),
    trigger_source varchar(20) NOT NULL DEFAULT 'MANUAL',
    idempotency_key varchar(128) NULL,
    timeout_seconds int NULL,
    max_tokens bigint NULL,
    max_cost numeric(18,6) NULL,
    final_run_id uuid NULL,
    failure_code varchar(60) NULL,
    cancelled_by uuid NULL REFERENCES users(id),
    started_at timestamptz NULL,
    finished_at timestamptz NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_agent_tasks_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT fk_agent_tasks_agent_workspace
        FOREIGN KEY (agent_id, workspace_id) REFERENCES agents (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_agent_tasks_version_agent
        FOREIGN KEY (agent_version_id, agent_id) REFERENCES agent_versions (id, agent_id) ON DELETE RESTRICT,
    CONSTRAINT ck_agent_tasks_input_hash CHECK (input_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_agent_tasks_status CHECK (status IN (
        'QUEUED', 'RUNNING', 'WAITING_APPROVAL', 'PAUSED',
        'SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT'
    )),
    CONSTRAINT ck_agent_tasks_priority CHECK (priority BETWEEN -10 AND 10),
    CONSTRAINT ck_agent_tasks_trigger CHECK (trigger_source IN (
        'MANUAL', 'CONTENT', 'AUTOMATION', 'OPTIMIZATION', 'OTHER'
    )),
    CONSTRAINT ck_agent_tasks_timeout CHECK (timeout_seconds IS NULL OR timeout_seconds BETWEEN 30 AND 3600),
    CONSTRAINT ck_agent_tasks_max_tokens CHECK (max_tokens IS NULL OR max_tokens > 0),
    CONSTRAINT ck_agent_tasks_max_cost CHECK (max_cost IS NULL OR max_cost >= 0),
    CONSTRAINT ck_agent_tasks_title CHECK (title IS NULL OR length(trim(title)) > 0)
);

CREATE UNIQUE INDEX uk_agent_tasks_ws_idempotency
    ON agent_tasks (workspace_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_agent_tasks_ws_status_created ON agent_tasks (workspace_id, status, created_at);
CREATE INDEX ix_agent_tasks_ws_requested_created ON agent_tasks (workspace_id, requested_by, created_at);
CREATE INDEX ix_agent_tasks_agent_created ON agent_tasks (agent_id, created_at);

-- ------------------------------------------------------------
-- agent_runs (each attempt is a run; (task_id, attempt) unique)
-- ------------------------------------------------------------
CREATE TABLE agent_runs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    task_id uuid NOT NULL,
    attempt int NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'RUNNING',
    agent_version_id uuid NOT NULL,
    prompt_version_id uuid NOT NULL REFERENCES prompt_versions(id) ON DELETE RESTRICT,
    model varchar(80) NOT NULL,
    result jsonb NULL,
    error_code varchar(60) NULL,
    error_message varchar(500) NULL,
    tokens_input int NOT NULL DEFAULT 0,
    tokens_output int NOT NULL DEFAULT 0,
    tokens_total int NOT NULL DEFAULT 0,
    cost_amount numeric(18,6) NOT NULL DEFAULT 0,
    cost_currency char(3) NOT NULL,
    tool_call_count int NOT NULL DEFAULT 0,
    approval_count int NOT NULL DEFAULT 0,
    decision_count int NOT NULL DEFAULT 0,
    started_at timestamptz NOT NULL,
    finished_at timestamptz NULL,
    heartbeat_at timestamptz NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_agent_runs_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_agent_runs_task_attempt UNIQUE (task_id, attempt),
    CONSTRAINT fk_agent_runs_task_workspace
        FOREIGN KEY (task_id, workspace_id) REFERENCES agent_tasks (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_agent_runs_version_workspace
        FOREIGN KEY (agent_version_id, workspace_id) REFERENCES agent_versions (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_agent_runs_attempt CHECK (attempt >= 1),
    CONSTRAINT ck_agent_runs_status CHECK (status IN (
        'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT'
    )),
    CONSTRAINT ck_agent_runs_tokens CHECK (
        tokens_input >= 0 AND tokens_output >= 0 AND tokens_total >= 0
    ),
    CONSTRAINT ck_agent_runs_cost CHECK (cost_amount >= 0),
    CONSTRAINT ck_agent_runs_currency CHECK (cost_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_agent_runs_counts CHECK (
        tool_call_count >= 0 AND approval_count >= 0 AND decision_count >= 0
    )
);

CREATE INDEX ix_agent_runs_ws_started ON agent_runs (workspace_id, started_at DESC);
CREATE INDEX ix_agent_runs_ws_status ON agent_runs (workspace_id, status);
CREATE INDEX ix_agent_runs_task ON agent_runs (task_id, attempt);

-- ------------------------------------------------------------
-- agent_run_steps (append-only trace; (run_id, step_index) unique)
-- ------------------------------------------------------------
CREATE TABLE agent_run_steps (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    task_id uuid NOT NULL,
    run_id uuid NOT NULL,
    step_index int NOT NULL,
    step_type varchar(20) NOT NULL,
    status varchar(20) NOT NULL,
    tool_id uuid NULL REFERENCES agent_tools(id) ON DELETE RESTRICT,
    tool_code varchar(100) NULL,
    call_id varchar(80) NULL,
    name varchar(120) NULL,
    input_digest char(64) NULL,
    output_digest char(64) NULL,
    detail jsonb NULL,
    started_at timestamptz NOT NULL,
    finished_at timestamptz NULL,
    duration_ms int NULL,
    error_code varchar(60) NULL,
    CONSTRAINT fk_agent_run_steps_run_workspace
        FOREIGN KEY (run_id, workspace_id) REFERENCES agent_runs (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_agent_run_steps_task_workspace
        FOREIGN KEY (task_id, workspace_id) REFERENCES agent_tasks (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT uk_agent_run_steps_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT ck_agent_run_steps_index CHECK (step_index >= 1),
    CONSTRAINT ck_agent_run_steps_type CHECK (step_type IN (
        'MODEL_CALL', 'TOOL_CALL', 'APPROVAL_WAIT', 'APPROVAL_DECISION', 'VALIDATION', 'ERROR'
    )),
    CONSTRAINT ck_agent_run_steps_status CHECK (status IN (
        'STARTED', 'SUCCEEDED', 'FAILED', 'DENIED', 'TIMED_OUT', 'WAITING'
    )),
    CONSTRAINT ck_agent_run_steps_digests CHECK (
        (input_digest IS NULL OR input_digest ~ '^[0-9a-f]{64}$')
        AND (output_digest IS NULL OR output_digest ~ '^[0-9a-f]{64}$')
    ),
    CONSTRAINT ck_agent_run_steps_duration CHECK (duration_ms IS NULL OR duration_ms >= 0)
);

CREATE UNIQUE INDEX uk_agent_run_steps_run_step ON agent_run_steps (run_id, step_index);
CREATE UNIQUE INDEX uk_agent_run_steps_run_call ON agent_run_steps (run_id, call_id)
    WHERE call_id IS NOT NULL;
CREATE INDEX ix_agent_run_steps_tool_code ON agent_run_steps (tool_code);

-- ------------------------------------------------------------
-- agent_task_outbox (4.8-owned transactional outbox; X-08)
-- ------------------------------------------------------------
CREATE TABLE agent_task_outbox (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    task_id uuid NOT NULL,
    run_id uuid NULL,
    event_type varchar(40) NOT NULL,
    payload jsonb NOT NULL DEFAULT '{}'::jsonb,
    dedupe_key char(64) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'PENDING',
    attempts int NOT NULL DEFAULT 0,
    max_attempts int NOT NULL DEFAULT 5,
    available_at timestamptz NOT NULL DEFAULT now(),
    claimed_by varchar(80) NULL,
    claimed_at timestamptz NULL,
    lease_expires_at timestamptz NULL,
    last_error varchar(500) NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_agent_task_outbox_id_workspace UNIQUE (id, workspace_id),
    CONSTRAINT uk_agent_task_outbox_ws_dedupe UNIQUE (workspace_id, dedupe_key),
    CONSTRAINT fk_agent_task_outbox_task_workspace
        FOREIGN KEY (task_id, workspace_id) REFERENCES agent_tasks (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT fk_agent_task_outbox_run_workspace
        FOREIGN KEY (run_id, workspace_id) REFERENCES agent_runs (id, workspace_id) ON DELETE RESTRICT,
    CONSTRAINT ck_agent_task_outbox_event CHECK (event_type IN (
        'DISPATCH_RUN', 'CANCEL_RUN', 'PAUSE_RUN', 'RESUME_RUN', 'EXPIRE_APPROVAL'
    )),
    CONSTRAINT ck_agent_task_outbox_status CHECK (status IN (
        'PENDING', 'CLAIMED', 'DELIVERED', 'FAILED', 'DEAD'
    )),
    CONSTRAINT ck_agent_task_outbox_attempts CHECK (attempts >= 0 AND max_attempts >= 1),
    CONSTRAINT ck_agent_task_outbox_dedupe CHECK (dedupe_key ~ '^[0-9a-f]{64}$')
);

CREATE INDEX ix_agent_task_outbox_status_available ON agent_task_outbox (status, available_at);
CREATE INDEX ix_agent_task_outbox_task_event ON agent_task_outbox (task_id, event_type);
