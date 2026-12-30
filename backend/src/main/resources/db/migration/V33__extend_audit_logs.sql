-- ============================================================
-- V33: 4.12.1 audit extension (design 4.12 §3.3.1; cross-doc X-11)
-- Extends audit_logs with actor_type / agent_run_id / correlation_id and
-- query indexes. The V4 table definition and the existing 8 action semantics
-- are unchanged. V1-V32 are not modified.
-- ============================================================

ALTER TABLE audit_logs
    ADD COLUMN actor_type varchar(20) NOT NULL DEFAULT 'USER';

ALTER TABLE audit_logs
    ADD COLUMN agent_run_id uuid NULL;

ALTER TABLE audit_logs
    ADD COLUMN correlation_id varchar(64) NULL;

-- Backfill existing rows: a missing actor means the operation was system-issued.
UPDATE audit_logs
SET actor_type = CASE WHEN actor_user_id IS NULL THEN 'SYSTEM' ELSE 'USER' END;

ALTER TABLE audit_logs
    ADD CONSTRAINT ck_audit_actor_type
        CHECK (actor_type IN ('USER', 'SYSTEM', 'AGENT'));

ALTER TABLE audit_logs
    ADD CONSTRAINT ck_audit_correlation_id
        CHECK (correlation_id IS NULL
            OR (length(btrim(correlation_id)) BETWEEN 1 AND 64));

CREATE INDEX idx_audit_workspace_resource_created
    ON audit_logs (workspace_id, resource_type, resource_id, created_at DESC);

CREATE INDEX idx_audit_workspace_action_created
    ON audit_logs (workspace_id, action, created_at DESC);

CREATE INDEX idx_audit_agent_run
    ON audit_logs (agent_run_id)
    WHERE agent_run_id IS NOT NULL;

CREATE INDEX idx_audit_correlation
    ON audit_logs (correlation_id)
    WHERE correlation_id IS NOT NULL;
