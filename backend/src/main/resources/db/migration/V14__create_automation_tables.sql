-- ============================================================
-- V14: Automation Phase 1 tables (4.9): outbox_events, scheduled_jobs, task_runs
-- Phase 3 workflow_* tables are deliberately NOT created (DEFERRED).
-- ============================================================

CREATE TABLE outbox_events (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NULL REFERENCES workspaces(id),
    event_type varchar(100) NOT NULL,
    aggregate_type varchar(60) NOT NULL,
    aggregate_id varchar(120) NOT NULL,
    payload jsonb NOT NULL DEFAULT '{}'::jsonb,
    dedupe_key varchar(200) NULL,
    status varchar(20) NOT NULL DEFAULT 'PENDING',
    attempts int NOT NULL DEFAULT 0,
    available_at timestamptz NOT NULL DEFAULT now(),
    locked_by varchar(80) NULL,
    locked_until timestamptz NULL,
    last_error_code varchar(60) NULL,
    last_error_summary varchar(500) NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    processed_at timestamptz NULL,
    CONSTRAINT ck_outbox_events_status CHECK (status IN ('PENDING', 'PROCESSING', 'DONE', 'FAILED', 'DEAD')),
    CONSTRAINT ck_outbox_events_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_outbox_events_event_type CHECK (event_type ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){2,3}$')
);

CREATE UNIQUE INDEX uk_outbox_dedupe ON outbox_events (workspace_id, event_type, dedupe_key)
    WHERE dedupe_key IS NOT NULL;
CREATE INDEX ix_outbox_events_status_available_at ON outbox_events (status, available_at);
CREATE INDEX ix_outbox_events_event_type_created_at ON outbox_events (event_type, created_at);
CREATE INDEX ix_outbox_events_aggregate ON outbox_events (aggregate_type, aggregate_id);
CREATE INDEX ix_outbox_events_workspace_created_at ON outbox_events (workspace_id, created_at);

CREATE TABLE scheduled_jobs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id),
    task_key varchar(100) NOT NULL,
    task_type varchar(80) NOT NULL,
    task_config jsonb NULL,
    job_kind varchar(20) NOT NULL,
    cron_expression varchar(120) NULL,
    timezone varchar(64) NOT NULL DEFAULT 'UTC',
    run_at timestamptz NULL,
    misfire_policy varchar(20) NOT NULL DEFAULT 'SKIP',
    catch_up_limit int NOT NULL DEFAULT 1,
    next_run_at timestamptz NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    attempts int NOT NULL DEFAULT 0,
    last_run_at timestamptz NULL,
    last_status varchar(20) NULL,
    last_error_code varchar(60) NULL,
    last_error_summary varchar(500) NULL,
    locked_by varchar(80) NULL,
    locked_until timestamptz NULL,
    created_by uuid NULL REFERENCES users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_scheduled_jobs_workspace_task_key UNIQUE (workspace_id, task_key),
    CONSTRAINT ck_scheduled_jobs_task_key CHECK (task_key ~ '^[a-z0-9][a-z0-9._-]{1,99}$'),
    CONSTRAINT ck_scheduled_jobs_job_kind CHECK (job_kind IN ('CRON', 'ONE_OFF')),
    CONSTRAINT ck_scheduled_jobs_misfire_policy CHECK (misfire_policy IN ('SKIP', 'RUN_ONCE', 'CATCH_UP')),
    CONSTRAINT ck_scheduled_jobs_catch_up_limit CHECK (catch_up_limit BETWEEN 1 AND 10),
    CONSTRAINT ck_scheduled_jobs_status CHECK (status IN ('ACTIVE', 'PAUSED', 'COMPLETED', 'CANCELLED', 'FAILED')),
    CONSTRAINT ck_scheduled_jobs_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_scheduled_jobs_kind_fields CHECK (
        (job_kind = 'CRON' AND cron_expression IS NOT NULL AND run_at IS NULL)
        OR (job_kind = 'ONE_OFF' AND run_at IS NOT NULL AND cron_expression IS NULL)
    )
);

CREATE INDEX ix_scheduled_jobs_status_next_run_at ON scheduled_jobs (status, next_run_at);
CREATE INDEX ix_scheduled_jobs_workspace_task_type ON scheduled_jobs (workspace_id, task_type);

CREATE TABLE task_runs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id),
    scheduled_job_id uuid NULL REFERENCES scheduled_jobs(id) ON DELETE SET NULL,
    task_type varchar(80) NOT NULL,
    trigger varchar(20) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'PENDING',
    attempts int NOT NULL DEFAULT 0,
    max_attempts int NOT NULL DEFAULT 3,
    available_at timestamptz NULL,
    deadline_at timestamptz NULL,
    idempotency_key varchar(200) NULL,
    locked_by varchar(80) NULL,
    locked_until timestamptz NULL,
    started_at timestamptz NULL,
    finished_at timestamptz NULL,
    error_code varchar(60) NULL,
    error_summary varchar(500) NULL,
    output_summary jsonb NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_task_runs_trigger CHECK (trigger IN ('SCHEDULE', 'MANUAL', 'SYSTEM', 'MISFIRE')),
    CONSTRAINT ck_task_runs_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'DEAD', 'CANCELLED')),
    CONSTRAINT ck_task_runs_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_task_runs_max_attempts CHECK (max_attempts BETWEEN 1 AND 10)
);

CREATE UNIQUE INDEX uk_task_run_idem ON task_runs (workspace_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_task_runs_ws_status_created ON task_runs (workspace_id, status, created_at DESC);
CREATE INDEX ix_task_runs_status_available ON task_runs (status, available_at);
CREATE INDEX ix_task_runs_type_created ON task_runs (task_type, created_at DESC);
CREATE INDEX ix_task_runs_scheduled_job ON task_runs (scheduled_job_id);
