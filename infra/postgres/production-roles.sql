-- AffiliateOS production PostgreSQL roles and grants.
--
-- Execute as a database administrator connected to the target database.
-- Run once before migrations and again after migrations.
--
-- This file deliberately does not set or change role passwords.
-- Provision LOGIN credentials separately through the production secret process.
-- No ALTER DEFAULT PRIVILEGES are configured: new tables require explicit grants.

-- 1. Create roles if they do not exist.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_roles WHERE rolname = 'affiliateos_owner'
    ) THEN
        CREATE ROLE affiliateos_owner;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_roles WHERE rolname = 'affiliateos_migrator'
    ) THEN
        CREATE ROLE affiliateos_migrator;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_roles WHERE rolname = 'affiliateos_app'
    ) THEN
        CREATE ROLE affiliateos_app;
    END IF;
END
$$;

-- 2. Enforce role attributes without changing passwords.
ALTER ROLE affiliateos_owner
    NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE
    NOREPLICATION NOBYPASSRLS NOINHERIT;

ALTER ROLE affiliateos_migrator
    LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE
    NOREPLICATION NOBYPASSRLS NOINHERIT;

ALTER ROLE affiliateos_app
    LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE
    NOREPLICATION NOBYPASSRLS NOINHERIT;

-- 3. Migrator may explicitly SET ROLE to owner, but does not inherit it.
GRANT affiliateos_owner TO affiliateos_migrator
    WITH SET TRUE, INHERIT FALSE;

-- App must never inherit the owner role.
REVOKE affiliateos_owner FROM affiliateos_app;

-- 4. Database and schema access.
DO $$
BEGIN
    EXECUTE format(
        'GRANT CONNECT ON DATABASE %I TO affiliateos_migrator',
        current_database()
    );

    EXECUTE format(
        'GRANT CONNECT ON DATABASE %I TO affiliateos_app',
        current_database()
    );
END
$$;

GRANT USAGE, CREATE ON SCHEMA public TO affiliateos_owner;
GRANT USAGE ON SCHEMA public TO affiliateos_migrator;
GRANT USAGE ON SCHEMA public TO affiliateos_app;

REVOKE CREATE ON SCHEMA public FROM affiliateos_migrator;
REVOKE CREATE ON SCHEMA public FROM affiliateos_app;

-- 5. Remove previously granted direct table privileges from the app role.
-- The following explicit grants define the intended application access.
REVOKE ALL PRIVILEGES ON ALL TABLES IN SCHEMA public
    FROM affiliateos_app;

REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public
    FROM affiliateos_app;

-- 6. Grant only the privileges required by the current application code.
DO $$
DECLARE
    table_name TEXT;
BEGIN
    -- SELECT, INSERT, UPDATE
    FOREACH table_name IN ARRAY ARRAY[
        'users',
        'workspaces',
        'workspace_memberships',
        'workspace_member_invitations',
        'refresh_sessions',
        'email_verification_tokens',
        'email_outbox'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- SELECT, INSERT, DELETE: role changes delete and re-insert membership_roles rows.
    IF to_regclass('public.membership_roles') IS NOT NULL THEN
        GRANT SELECT, INSERT, DELETE ON TABLE public.membership_roles
            TO affiliateos_app;
    END IF;

    -- SELECT only
    FOREACH table_name IN ARRAY ARRAY[
        'roles',
        'permissions',
        'role_permissions'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- Affiliate (4.3): catalog is read-only for the application.
    IF to_regclass('public.affiliate_networks') IS NOT NULL THEN
        GRANT SELECT ON TABLE public.affiliate_networks
            TO affiliateos_app;
    END IF;

    -- Affiliate tenant tables: SELECT, INSERT, UPDATE.
    FOREACH table_name IN ARRAY ARRAY[
        'network_accounts',
        'programs',
        'offers',
        'commission_rules'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- Credentials: DELETE is required for the credentials DELETE endpoint.
    IF to_regclass('public.network_account_credentials') IS NOT NULL THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.network_account_credentials
            TO affiliateos_app;
    END IF;

    -- Rule tiers are replaced on rule update (DELETE + INSERT).
    IF to_regclass('public.commission_rule_tiers') IS NOT NULL THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.commission_rule_tiers
            TO affiliateos_app;
    END IF;

    -- Automation (4.9 Phase 1): outbox/scheduler/task tables are SELECT, INSERT, UPDATE.
    FOREACH table_name IN ARRAY ARRAY[
        'outbox_events',
        'scheduled_jobs',
        'task_runs'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- Campaign (4.4 Phase A): catalog is read-only; tenant tables SELECT/INSERT/UPDATE.
    IF to_regclass('public.traffic_sources') IS NOT NULL THEN
        GRANT SELECT ON TABLE public.traffic_sources TO affiliateos_app;
    END IF;

    FOREACH table_name IN ARRAY ARRAY[
        'traffic_source_accounts',
        'campaigns',
        'campaign_offers',
        'ad_groups',
        'ads',
        'campaign_ad_mappings',
        'placements',
        'tracking_links',
        'launch_tasks'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- campaign tags are replaced as a set (DELETE + INSERT).
    IF to_regclass('public.campaign_tags') IS NOT NULL THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.campaign_tags
            TO affiliateos_app;
    END IF;

    -- Launch task results are immutable: INSERT + SELECT only.
    IF to_regclass('public.launch_task_results') IS NOT NULL THEN
        GRANT SELECT, INSERT ON TABLE public.launch_task_results
            TO affiliateos_app;
    END IF;

    -- Tracking / attribution (4.6 Phase A): 4.6 owns these tables.
    -- fx_rates is a GLOBAL reference table (no workspace_id) and append-only: SELECT/INSERT only.
    IF to_regclass('public.fx_rates') IS NOT NULL THEN
        GRANT SELECT, INSERT ON TABLE public.fx_rates TO affiliateos_app;
    END IF;

    FOREACH table_name IN ARRAY ARRAY[
        'network_account_webhooks',
        'webhook_events',
        'conversions',
        'attribution_records',
        'google_ads_daily_metrics',
        'reconciliation_runs',
        'data_sync_state',
        'metric_day_state',
        'data_quality_events'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- Append-only / immutable tracking tables: SELECT + INSERT only.
    FOREACH table_name IN ARRAY ARRAY[
        'conversion_status_history',
        'google_ads_metric_batches',
        'reconciliation_records'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- Integration Hub (4.11): provider catalog read-only; tenant tables SELECT/INSERT/UPDATE.
    IF to_regclass('public.integration_providers') IS NOT NULL THEN
        GRANT SELECT ON TABLE public.integration_providers TO affiliateos_app;
    END IF;

    FOREACH table_name IN ARRAY ARRAY[
        'integration_connections',
        'integration_credentials',
        'integration_oauth_states',
        'integration_sync_runs',
        'integration_webhook_endpoints',
        'integration_webhook_deliveries'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- Audit (4.12): append-only (SELECT, INSERT); no UPDATE/DELETE.
    IF to_regclass('public.audit_logs') IS NOT NULL THEN
        GRANT SELECT, INSERT ON TABLE public.audit_logs TO affiliateos_app;
    END IF;

    -- Notifications / usage (4.12): tenant tables SELECT/INSERT/UPDATE; templates catalog read-only.
    IF to_regclass('public.notification_templates') IS NOT NULL THEN
        GRANT SELECT ON TABLE public.notification_templates TO affiliateos_app;
    END IF;

    IF to_regclass('public.notification_preferences') IS NOT NULL THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE public.notification_preferences
            TO affiliateos_app;
    END IF;

    IF to_regclass('public.usage_records') IS NOT NULL THEN
        GRANT SELECT, INSERT ON TABLE public.usage_records TO affiliateos_app;
    END IF;

    FOREACH table_name IN ARRAY ARRAY[
        'notifications',
        'notification_deliveries',
        'system_alert_channels'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- AI Agent Platform (4.8): owned tables. Mutable tenant tables SELECT/INSERT/UPDATE;
    -- append-only streams SELECT/INSERT; global registries SELECT only.
    -- PB-3 cleanup prerequisite (2027-01-02): DELETE is granted on exactly four AI tables below
    -- (agent_runs, agent_task_outbox, agent_run_steps, model_usage_records) so the retention cleanup can
    -- remove terminal run rows and their steps/outbox/usage rows. Every other AI table stays without DELETE.
    FOREACH table_name IN ARRAY ARRAY[
        'agents',
        'agent_versions',
        'agent_version_tools',
        'prompt_versions',
        'agent_tasks',
        'agent_approvals',
        'ai_decisions'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    FOREACH table_name IN ARRAY ARRAY[
        'ai_decision_events',
        'ai_decision_evaluations'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- PB-3 retention cleanup (2027-01-02): only these four AI tables receive DELETE.
    -- agent_runs / agent_task_outbox keep UPDATE (state transitions) and gain DELETE;
    -- agent_run_steps / model_usage_records stay append-only for the app (no UPDATE) and gain DELETE.
    FOREACH table_name IN ARRAY ARRAY[
        'agent_runs',
        'agent_task_outbox'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    FOREACH table_name IN ARRAY ARRAY[
        'agent_run_steps',
        'model_usage_records'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, DELETE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- Global reference tables (seeded by migration; no tenant rows).
    FOREACH table_name IN ARRAY ARRAY[
        'agent_tools',
        'model_pricing',
        'action_policies'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- Analytics & Reporting (4.10): materialized metrics are fully managed by the
    -- application (SELECT/INSERT/UPDATE/DELETE for window recompute); refresh runs
    -- and reporting settings are SELECT/INSERT/UPDATE.
    FOREACH table_name IN ARRAY ARRAY[
        'daily_metrics',
        'campaign_metrics'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    FOREACH table_name IN ARRAY ARRAY[
        'metric_refresh_runs',
        'workspace_reporting_settings'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    -- Analytics exports (4.10.6): export_jobs SELECT/INSERT/UPDATE (worker updates
    -- state/file metadata; no DELETE - job metadata is kept).
    IF to_regclass('public.export_jobs') IS NOT NULL THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE public.export_jobs
            TO affiliateos_app;
    END IF;

    -- Analytics anomalies (4.10.5): metric_anomalies SELECT/INSERT/UPDATE (rule
    -- evaluation upserts findings and transitions states; no DELETE - history kept).
    IF to_regclass('public.metric_anomalies') IS NOT NULL THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE public.metric_anomalies
            TO affiliateos_app;
    END IF;

    -- Commission / Revenue (4.7 Phase A): append-only ledger tables are INSERT + SELECT only;
    -- mutable projection/settlement/payout/reconciliation tables additionally get UPDATE.
    FOREACH table_name IN ARRAY ARRAY[
        'commission_platform_observations',
        'commission_transactions',
        'commission_status_history',
        'settlement_status_history',
        'payout_status_history'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    FOREACH table_name IN ARRAY ARRAY[
        'commission_estimates',
        'commission_adjustments',
        'commission_current_state',
        'settlements',
        'settlement_items',
        'payout_records',
        'commission_reconciliation_records',
        'commission_reconciliation_runs'
    ]
    LOOP
        IF to_regclass(format('public.%I', table_name)) IS NOT NULL THEN
            EXECUTE format(
                'GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO affiliateos_app',
                table_name
            );
        END IF;
    END LOOP;

    IF to_regclass('public.commission_facts') IS NOT NULL THEN
        GRANT SELECT ON TABLE public.commission_facts TO affiliateos_app;
    END IF;

    -- Analytics revenue metrics (4.10.3): revenue_metrics is fully managed by the
    -- refresh (window recompute deletes+inserts per day) -> SELECT/INSERT/UPDATE/DELETE.
    IF to_regclass('public.revenue_metrics') IS NOT NULL THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.revenue_metrics
            TO affiliateos_app;
    END IF;

    -- Flyway schema history: SELECT only.
    IF to_regclass('public.flyway_schema_history') IS NOT NULL THEN
        EXECUTE
            'GRANT SELECT ON TABLE public.flyway_schema_history '
            'TO affiliateos_app';
    END IF;
END
$$;

-- audit_logs is append-only for the application (SELECT, INSERT).
-- Affiliate notes: affiliate_networks is SELECT-only; credentials and rule tiers
-- additionally receive DELETE (credential delete / tier replacement).
-- flyway_schema_history is SELECT-only for affiliateos_app.
--
-- DELETE is granted only where a feature requires it (membership_roles, network_account_credentials,
-- commission_rule_tiers, campaign_tags, daily_metrics, campaign_metrics, revenue_metrics, and - for the
-- PB-3 retention cleanup - agent_runs, agent_task_outbox, agent_run_steps, model_usage_records).
-- Everything else intentionally has no DELETE, TRUNCATE, REFERENCES, TRIGGER, or sequence grants.
-- New tables require an explicit review and an explicit grant update here.
