-- ============================================================
-- V16: tenant-isolation DB invariants for automation tables (4.9 audit P1-1)
-- scheduled_jobs / task_runs get UNIQUE (id, workspace_id); task_runs.scheduled_job_id
-- becomes a composite FK (scheduled_job_id, workspace_id) -> scheduled_jobs(id, workspace_id)
-- with ON DELETE SET NULL (scheduled_job_id) so deleting a job keeps workspace_id.
-- V14/V15 are not modified.
-- ============================================================

ALTER TABLE scheduled_jobs
    ADD CONSTRAINT uk_scheduled_jobs_id_workspace UNIQUE (id, workspace_id);

ALTER TABLE task_runs
    ADD CONSTRAINT uk_task_runs_id_workspace UNIQUE (id, workspace_id);

-- Drop the original single-column FK (name is PG-generated; look it up by shape).
DO $$
DECLARE
    constraint_name text;
BEGIN
    FOR constraint_name IN
        SELECT con.conname
        FROM pg_constraint con
        WHERE con.conrelid = 'task_runs'::regclass
          AND con.contype = 'f'
          AND con.confrelid = 'scheduled_jobs'::regclass
          AND array_length(con.conkey, 1) = 1
    LOOP
        EXECUTE format('ALTER TABLE task_runs DROP CONSTRAINT %I', constraint_name);
    END LOOP;
END
$$;

ALTER TABLE task_runs
    ADD CONSTRAINT fk_task_runs_scheduled_job_workspace
        FOREIGN KEY (scheduled_job_id, workspace_id)
        REFERENCES scheduled_jobs (id, workspace_id)
        ON DELETE SET NULL (scheduled_job_id);
