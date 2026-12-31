-- ============================================================
-- V49: Analytics exports (4.10.6). export_jobs: async CSV export jobs.
-- Phase A report types: OVERVIEW_TREND / CAMPAIGN_PERFORMANCE (REVENUE and
-- ANOMALIES are reserved in the CHECK but rejected by the API until 4.10.3 /
-- 4.10.5 land). Files live in the local ExportFileStore (file_ref is an
-- internal relative path and is never returned to clients); expires_at =
-- finished_at + 7 days (configurable); the export worker marks overdue jobs
-- EXPIRED and deletes their files. Job metadata is kept.
-- ============================================================

CREATE TABLE export_jobs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id uuid NOT NULL REFERENCES workspaces(id) ON DELETE RESTRICT,
    requested_by uuid NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    report_type varchar(40) NOT NULL,
    params jsonb NOT NULL DEFAULT '{}'::jsonb,
    status varchar(20) NOT NULL DEFAULT 'QUEUED',
    idempotency_key varchar(128) NULL,
    file_store varchar(20) NULL,
    file_ref varchar(500) NULL,
    file_size_bytes bigint NULL,
    row_count int NULL,
    error_code varchar(60) NULL,
    error_message varchar(500) NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    started_at timestamptz NULL,
    finished_at timestamptz NULL,
    expires_at timestamptz NULL,
    downloaded_count int NOT NULL DEFAULT 0,
    CONSTRAINT uk_export_jobs_id_ws UNIQUE (id, workspace_id),
    CONSTRAINT ck_export_jobs_report_type CHECK (report_type IN (
        'OVERVIEW_TREND', 'CAMPAIGN_PERFORMANCE', 'REVENUE', 'ANOMALIES')),
    CONSTRAINT ck_export_jobs_status CHECK (status IN (
        'QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'EXPIRED')),
    CONSTRAINT ck_export_jobs_idem CHECK (
        idempotency_key IS NULL
        OR (length(trim(idempotency_key)) > 0 AND length(idempotency_key) <= 128)),
    CONSTRAINT ck_export_jobs_file_store CHECK (
        file_store IS NULL OR file_store IN ('LOCAL', 'OBJECT_STORAGE')),
    CONSTRAINT ck_export_jobs_params CHECK (
        jsonb_typeof(params) = 'object' AND pg_column_size(params) <= 4096),
    CONSTRAINT ck_export_jobs_counts CHECK (
        (row_count IS NULL OR row_count >= 0)
        AND (file_size_bytes IS NULL OR file_size_bytes >= 0)
        AND downloaded_count >= 0),
    CONSTRAINT ck_export_jobs_error CHECK (
        (error_code IS NULL OR length(error_code) <= 60)
        AND (error_message IS NULL OR length(error_message) <= 500)),
    CONSTRAINT ck_export_jobs_expiry CHECK (
        expires_at IS NULL OR finished_at IS NULL OR expires_at >= finished_at),
    CONSTRAINT ck_export_jobs_file_ref CHECK (
        file_ref IS NULL OR length(trim(file_ref)) > 0)
);

CREATE UNIQUE INDEX uk_export_jobs_idem
    ON export_jobs (workspace_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_export_jobs_ws_status_created
    ON export_jobs (workspace_id, status, created_at DESC);
CREATE INDEX ix_export_jobs_ws_expires
    ON export_jobs (workspace_id, expires_at);
CREATE INDEX ix_export_jobs_status_created
    ON export_jobs (status, created_at);
