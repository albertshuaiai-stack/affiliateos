package com.affiliateos.backend.platform.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class DatabaseRolesPostgresIntegrationTests {

    private static final String MIGRATOR_ROLE = "affiliateos_migrator";
    private static final String APP_ROLE = "affiliateos_app";

    private static final String MIGRATOR_PASSWORD =
            "migration-test-password";

    private static final String APP_PASSWORD =
            "application-test-password";

    private static final String PROBE_SEQUENCE =
            "permission_probe_seq";

    @org.testcontainers.junit.jupiter.Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_database_roles_test")
                    .withUsername("affiliateos_test")
                    .withPassword("affiliateos_test");

    @TempDir
    Path tempDir;

    @Test
    void shouldEnforceProductionDatabaseRoleBoundaries() throws Exception {
        copyRoleScriptToContainer();

        // First execution: roles and schema privileges before migrations.
        executeRoleScript();

        setRolePassword(MIGRATOR_ROLE, MIGRATOR_PASSWORD);
        setRolePassword(APP_ROLE, APP_PASSWORD);

        assertMigratorCannotCreateObjectsWithoutRoleSwitch();

        // Run the real production migration runner against this isolated DB.
        Path passwordFile = tempDir.resolve("migration-password");
        Files.writeString(passwordFile, MIGRATOR_PASSWORD);

        Map<String, String> environment = new HashMap<>();
        environment.put(
                "AFFILIATEOS_MIGRATION_DB_URL",
                POSTGRES.getJdbcUrl()
        );
        environment.put(
                "AFFILIATEOS_MIGRATION_DB_USERNAME",
                MIGRATOR_ROLE
        );
        environment.put(
                "AFFILIATEOS_MIGRATION_DB_PASSWORD_FILE",
                passwordFile.toString()
        );

        assertEquals(0, MigrationMain.run(environment));

        assertObjectOwner("users", "affiliateos_owner");
        assertObjectOwner("flyway_schema_history", "affiliateos_owner");

        // Create a sequence and deliberately grant it to App.
        // The second script execution must remove this accidental grant.
        createSequenceAndGrantToApp();

        // Second execution: apply application table grants after migrations.
        executeRoleScript();

        assertRoleAttributes();
        assertAppTablePrivileges();
        assertAppCannotCreateObjects();
        assertSequencePrivilegesRevoked();
    }

    private void copyRoleScriptToContainer() throws Exception {
        Path script = locateRoleScript();

        POSTGRES.copyFileToContainer(
                MountableFile.forHostPath(script),
                "/tmp/production-roles.sql"
        );
    }

    private Path locateRoleScript() {
        Path fromRepositoryRoot =
                Path.of("infra/postgres/production-roles.sql");

        Path fromBackendDirectory =
                Path.of("../infra/postgres/production-roles.sql");

        if (Files.isRegularFile(fromRepositoryRoot)) {
            return fromRepositoryRoot.toAbsolutePath().normalize();
        }

        if (Files.isRegularFile(fromBackendDirectory)) {
            return fromBackendDirectory.toAbsolutePath().normalize();
        }

        throw new IllegalStateException(
                "Cannot locate infra/postgres/production-roles.sql"
        );
    }

    private void executeRoleScript() throws Exception {
        Container.ExecResult result = POSTGRES.execInContainer(
                "psql",
                "-v",
                "ON_ERROR_STOP=1",
                "-U",
                POSTGRES.getUsername(),
                "-d",
                POSTGRES.getDatabaseName(),
                "-f",
                "/tmp/production-roles.sql"
        );

        assertEquals(
                0,
                result.getExitCode(),
                "Role SQL failed:\n" + result.getStderr()
                        + "\n" + result.getStdout()
        );
    }

    private void setRolePassword(String role, String password)
            throws SQLException {

        try (Connection connection = openAdminConnection();
             Statement statement = connection.createStatement()) {

            statement.execute(
                    "ALTER ROLE " + role + " PASSWORD '" + password + "'"
            );
        }
    }

    private void assertMigratorCannotCreateObjectsWithoutRoleSwitch()
            throws SQLException {

        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                MIGRATOR_ROLE,
                MIGRATOR_PASSWORD
        );
             Statement statement = connection.createStatement()) {

            assertThrows(
                    SQLException.class,
                    () -> statement.execute(
                            "CREATE TABLE public.migrator_permission_probe "
                                    + "(id INTEGER)"
                    )
            );
        }
    }

    private void createSequenceAndGrantToApp() throws SQLException {
        try (Connection connection = openAdminConnection();
             Statement statement = connection.createStatement()) {

            statement.execute("SET ROLE affiliateos_owner");
            statement.execute(
                    "CREATE SEQUENCE public." + PROBE_SEQUENCE
            );
            statement.execute("RESET ROLE");

            statement.execute(
                    "GRANT ALL PRIVILEGES ON SEQUENCE public."
                            + PROBE_SEQUENCE + " TO " + APP_ROLE
            );
        }
    }

    private void assertRoleAttributes() throws SQLException {
        String sql = """
                SELECT rolname, rolsuper, rolinherit, rolcreaterole,
                       rolcreatedb, rolcanlogin, rolreplication, rolbypassrls
                FROM pg_roles
                WHERE rolname IN (
                    'affiliateos_owner',
                    'affiliateos_migrator',
                    'affiliateos_app'
                )
                """;

        try (Connection connection = openAdminConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {

            int count = 0;

            while (result.next()) {
                count++;

                String role = result.getString("rolname");

                assertFalse(result.getBoolean("rolsuper"));
                assertFalse(result.getBoolean("rolcreaterole"));
                assertFalse(result.getBoolean("rolcreatedb"));
                assertFalse(result.getBoolean("rolreplication"));
                assertFalse(result.getBoolean("rolbypassrls"));

                if ("affiliateos_owner".equals(role)) {
                    assertFalse(result.getBoolean("rolcanlogin"));
                    assertFalse(result.getBoolean("rolinherit"));
                } else {
                    assertTrue(result.getBoolean("rolcanlogin"));
                    assertFalse(result.getBoolean("rolinherit"));
                }
            }

            assertEquals(3, count);
        }

        try (Connection connection = openAdminConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT set_option, inherit_option
                     FROM pg_auth_members m
                     JOIN pg_roles parent ON parent.oid = m.roleid
                     JOIN pg_roles member ON member.oid = m.member
                     WHERE parent.rolname = 'affiliateos_owner'
                       AND member.rolname = 'affiliateos_migrator'
                     """)) {

            assertTrue(result.next());
            assertTrue(result.getBoolean("set_option"));
            assertFalse(result.getBoolean("inherit_option"));
            assertFalse(result.next());
        }
    }

    private void assertAppTablePrivileges() throws SQLException {
        try (Connection connection = openAppConnection();
             Statement statement = connection.createStatement()) {

            assertPrivilege(statement, "users", "SELECT", true);
            assertPrivilege(statement, "users", "INSERT", true);
            assertPrivilege(statement, "users", "UPDATE", true);
            assertPrivilege(statement, "users", "DELETE", false);
            assertPrivilege(statement, "workspace_member_invitations", "SELECT", true);
            assertPrivilege(statement, "workspace_member_invitations", "INSERT", true);
            assertPrivilege(statement, "workspace_member_invitations", "UPDATE", true);
            assertPrivilege(statement, "workspace_member_invitations", "DELETE", false);

            assertPrivilege(statement, "email_outbox", "SELECT", true);
            assertPrivilege(statement, "email_outbox", "INSERT", true);
            assertPrivilege(statement, "email_outbox", "UPDATE", true);
            assertPrivilege(statement, "email_outbox", "DELETE", false);

            assertPrivilege(statement, "membership_roles", "SELECT", true);
            assertPrivilege(statement, "membership_roles", "INSERT", true);
            assertPrivilege(statement, "membership_roles", "UPDATE", false);
            assertPrivilege(statement, "membership_roles", "DELETE", true);

            assertPrivilege(statement, "roles", "SELECT", true);
            assertPrivilege(statement, "roles", "INSERT", false);
            assertPrivilege(statement, "roles", "UPDATE", false);
            assertPrivilege(statement, "roles", "DELETE", false);

            assertPrivilege(statement, "affiliate_networks", "SELECT", true);
            assertPrivilege(statement, "affiliate_networks", "INSERT", false);
            assertPrivilege(statement, "affiliate_networks", "UPDATE", false);
            assertPrivilege(statement, "affiliate_networks", "DELETE", false);

            assertPrivilege(statement, "network_accounts", "SELECT", true);
            assertPrivilege(statement, "network_accounts", "INSERT", true);
            assertPrivilege(statement, "network_accounts", "UPDATE", true);
            assertPrivilege(statement, "network_accounts", "DELETE", false);

            assertPrivilege(statement, "network_account_credentials", "SELECT", true);
            assertPrivilege(statement, "network_account_credentials", "INSERT", true);
            assertPrivilege(statement, "network_account_credentials", "UPDATE", true);
            assertPrivilege(statement, "network_account_credentials", "DELETE", true);

            assertPrivilege(statement, "programs", "SELECT", true);
            assertPrivilege(statement, "programs", "INSERT", true);
            assertPrivilege(statement, "programs", "UPDATE", true);
            assertPrivilege(statement, "programs", "DELETE", false);

            assertPrivilege(statement, "offers", "SELECT", true);
            assertPrivilege(statement, "offers", "INSERT", true);
            assertPrivilege(statement, "offers", "UPDATE", true);
            assertPrivilege(statement, "offers", "DELETE", false);

            assertPrivilege(statement, "commission_rules", "SELECT", true);
            assertPrivilege(statement, "commission_rules", "INSERT", true);
            assertPrivilege(statement, "commission_rules", "UPDATE", true);
            assertPrivilege(statement, "commission_rules", "DELETE", false);

            assertPrivilege(statement, "commission_rule_tiers", "SELECT", true);
            assertPrivilege(statement, "commission_rule_tiers", "INSERT", true);
            assertPrivilege(statement, "commission_rule_tiers", "UPDATE", true);
            assertPrivilege(statement, "commission_rule_tiers", "DELETE", true);

            assertPrivilege(statement, "traffic_sources", "SELECT", true);
            assertPrivilege(statement, "traffic_sources", "INSERT", false);
            assertPrivilege(statement, "traffic_sources", "UPDATE", false);
            assertPrivilege(statement, "traffic_sources", "DELETE", false);

            assertPrivilege(statement, "traffic_source_accounts", "SELECT", true);
            assertPrivilege(statement, "traffic_source_accounts", "INSERT", true);
            assertPrivilege(statement, "traffic_source_accounts", "UPDATE", true);
            assertPrivilege(statement, "traffic_source_accounts", "DELETE", false);

            assertPrivilege(statement, "campaigns", "SELECT", true);
            assertPrivilege(statement, "campaigns", "INSERT", true);
            assertPrivilege(statement, "campaigns", "UPDATE", true);
            assertPrivilege(statement, "campaigns", "DELETE", false);

            assertPrivilege(statement, "campaign_offers", "SELECT", true);
            assertPrivilege(statement, "campaign_offers", "INSERT", true);
            assertPrivilege(statement, "campaign_offers", "UPDATE", true);
            assertPrivilege(statement, "campaign_offers", "DELETE", false);

            assertPrivilege(statement, "ad_groups", "SELECT", true);
            assertPrivilege(statement, "ad_groups", "INSERT", true);
            assertPrivilege(statement, "ad_groups", "UPDATE", true);
            assertPrivilege(statement, "ad_groups", "DELETE", false);

            assertPrivilege(statement, "ads", "SELECT", true);
            assertPrivilege(statement, "ads", "INSERT", true);
            assertPrivilege(statement, "ads", "UPDATE", true);
            assertPrivilege(statement, "ads", "DELETE", false);

            assertPrivilege(statement, "campaign_ad_mappings", "SELECT", true);
            assertPrivilege(statement, "campaign_ad_mappings", "INSERT", true);
            assertPrivilege(statement, "campaign_ad_mappings", "UPDATE", true);
            assertPrivilege(statement, "campaign_ad_mappings", "DELETE", false);

            assertPrivilege(statement, "placements", "SELECT", true);
            assertPrivilege(statement, "placements", "INSERT", true);
            assertPrivilege(statement, "placements", "UPDATE", true);
            assertPrivilege(statement, "placements", "DELETE", false);

            assertPrivilege(statement, "tracking_links", "SELECT", true);
            assertPrivilege(statement, "tracking_links", "INSERT", true);
            assertPrivilege(statement, "tracking_links", "UPDATE", true);
            assertPrivilege(statement, "tracking_links", "DELETE", false);

            assertPrivilege(statement, "launch_tasks", "SELECT", true);
            assertPrivilege(statement, "launch_tasks", "INSERT", true);
            assertPrivilege(statement, "launch_tasks", "UPDATE", true);
            assertPrivilege(statement, "launch_tasks", "DELETE", false);

            assertPrivilege(statement, "campaign_tags", "SELECT", true);
            assertPrivilege(statement, "campaign_tags", "INSERT", true);
            assertPrivilege(statement, "campaign_tags", "UPDATE", true);
            assertPrivilege(statement, "campaign_tags", "DELETE", true);

            assertPrivilege(statement, "launch_task_results", "SELECT", true);
            assertPrivilege(statement, "launch_task_results", "INSERT", true);
            assertPrivilege(statement, "launch_task_results", "UPDATE", false);
            assertPrivilege(statement, "launch_task_results", "DELETE", false);

            assertPrivilege(statement, "fx_rates", "SELECT", true);
            assertPrivilege(statement, "fx_rates", "INSERT", true);
            assertPrivilege(statement, "fx_rates", "UPDATE", false);
            assertPrivilege(statement, "fx_rates", "DELETE", false);

            assertPrivilege(statement, "network_account_webhooks", "SELECT", true);
            assertPrivilege(statement, "network_account_webhooks", "INSERT", true);
            assertPrivilege(statement, "network_account_webhooks", "UPDATE", true);
            assertPrivilege(statement, "network_account_webhooks", "DELETE", false);

            assertPrivilege(statement, "webhook_events", "SELECT", true);
            assertPrivilege(statement, "webhook_events", "INSERT", true);
            assertPrivilege(statement, "webhook_events", "UPDATE", true);
            assertPrivilege(statement, "webhook_events", "DELETE", false);

            assertPrivilege(statement, "conversions", "SELECT", true);
            assertPrivilege(statement, "conversions", "INSERT", true);
            assertPrivilege(statement, "conversions", "UPDATE", true);
            assertPrivilege(statement, "conversions", "DELETE", false);

            assertPrivilege(statement, "conversion_status_history", "SELECT", true);
            assertPrivilege(statement, "conversion_status_history", "INSERT", true);
            assertPrivilege(statement, "conversion_status_history", "UPDATE", false);
            assertPrivilege(statement, "conversion_status_history", "DELETE", false);

            assertPrivilege(statement, "attribution_records", "SELECT", true);
            assertPrivilege(statement, "attribution_records", "INSERT", true);
            assertPrivilege(statement, "attribution_records", "UPDATE", true);
            assertPrivilege(statement, "attribution_records", "DELETE", false);

            assertPrivilege(statement, "google_ads_metric_batches", "SELECT", true);
            assertPrivilege(statement, "google_ads_metric_batches", "INSERT", true);
            assertPrivilege(statement, "google_ads_metric_batches", "UPDATE", false);
            assertPrivilege(statement, "google_ads_metric_batches", "DELETE", false);

            assertPrivilege(statement, "google_ads_daily_metrics", "SELECT", true);
            assertPrivilege(statement, "google_ads_daily_metrics", "INSERT", true);
            assertPrivilege(statement, "google_ads_daily_metrics", "UPDATE", true);
            assertPrivilege(statement, "google_ads_daily_metrics", "DELETE", false);

            assertPrivilege(statement, "reconciliation_runs", "SELECT", true);
            assertPrivilege(statement, "reconciliation_runs", "INSERT", true);
            assertPrivilege(statement, "reconciliation_runs", "UPDATE", true);
            assertPrivilege(statement, "reconciliation_runs", "DELETE", false);

            assertPrivilege(statement, "reconciliation_records", "SELECT", true);
            assertPrivilege(statement, "reconciliation_records", "INSERT", true);
            assertPrivilege(statement, "reconciliation_records", "UPDATE", false);
            assertPrivilege(statement, "reconciliation_records", "DELETE", false);

            assertPrivilege(statement, "data_sync_state", "SELECT", true);
            assertPrivilege(statement, "data_sync_state", "INSERT", true);
            assertPrivilege(statement, "data_sync_state", "UPDATE", true);
            assertPrivilege(statement, "data_sync_state", "DELETE", false);

            assertPrivilege(statement, "metric_day_state", "SELECT", true);
            assertPrivilege(statement, "metric_day_state", "INSERT", true);
            assertPrivilege(statement, "metric_day_state", "UPDATE", true);
            assertPrivilege(statement, "metric_day_state", "DELETE", false);

            assertPrivilege(statement, "data_quality_events", "SELECT", true);
            assertPrivilege(statement, "data_quality_events", "INSERT", true);
            assertPrivilege(statement, "data_quality_events", "UPDATE", true);
            assertPrivilege(statement, "data_quality_events", "DELETE", false);

            assertPrivilege(statement, "commission_platform_observations", "SELECT", true);
            assertPrivilege(statement, "commission_platform_observations", "INSERT", true);
            assertPrivilege(statement, "commission_platform_observations", "UPDATE", false);
            assertPrivilege(statement, "commission_platform_observations", "DELETE", false);
            assertPrivilege(statement, "commission_estimates", "SELECT", true);
            assertPrivilege(statement, "commission_estimates", "INSERT", true);
            assertPrivilege(statement, "commission_estimates", "UPDATE", true);
            assertPrivilege(statement, "commission_estimates", "DELETE", false);
            assertPrivilege(statement, "commission_transactions", "SELECT", true);
            assertPrivilege(statement, "commission_transactions", "INSERT", true);
            assertPrivilege(statement, "commission_transactions", "UPDATE", false);
            assertPrivilege(statement, "commission_transactions", "DELETE", false);
            assertPrivilege(statement, "commission_adjustments", "SELECT", true);
            assertPrivilege(statement, "commission_adjustments", "INSERT", true);
            assertPrivilege(statement, "commission_adjustments", "UPDATE", true);
            assertPrivilege(statement, "commission_adjustments", "DELETE", false);
            assertPrivilege(statement, "commission_current_state", "SELECT", true);
            assertPrivilege(statement, "commission_current_state", "INSERT", true);
            assertPrivilege(statement, "commission_current_state", "UPDATE", true);
            assertPrivilege(statement, "commission_current_state", "DELETE", false);
            assertPrivilege(statement, "commission_facts", "SELECT", true);
            assertPrivilege(statement, "commission_facts", "INSERT", false);
            assertPrivilege(statement, "commission_facts", "UPDATE", false);
            assertPrivilege(statement, "commission_facts", "DELETE", false);
            assertPrivilege(statement, "commission_status_history", "SELECT", true);
            assertPrivilege(statement, "commission_status_history", "INSERT", true);
            assertPrivilege(statement, "commission_status_history", "UPDATE", false);
            assertPrivilege(statement, "commission_status_history", "DELETE", false);
            assertPrivilege(statement, "settlements", "SELECT", true);
            assertPrivilege(statement, "settlements", "INSERT", true);
            assertPrivilege(statement, "settlements", "UPDATE", true);
            assertPrivilege(statement, "settlements", "DELETE", false);
            assertPrivilege(statement, "settlement_items", "SELECT", true);
            assertPrivilege(statement, "settlement_items", "INSERT", true);
            assertPrivilege(statement, "settlement_items", "UPDATE", true);
            assertPrivilege(statement, "settlement_items", "DELETE", false);
            assertPrivilege(statement, "settlement_status_history", "SELECT", true);
            assertPrivilege(statement, "settlement_status_history", "INSERT", true);
            assertPrivilege(statement, "settlement_status_history", "UPDATE", false);
            assertPrivilege(statement, "settlement_status_history", "DELETE", false);
            assertPrivilege(statement, "payout_records", "SELECT", true);
            assertPrivilege(statement, "payout_records", "INSERT", true);
            assertPrivilege(statement, "payout_records", "UPDATE", true);
            assertPrivilege(statement, "payout_records", "DELETE", false);
            assertPrivilege(statement, "payout_status_history", "SELECT", true);
            assertPrivilege(statement, "payout_status_history", "INSERT", true);
            assertPrivilege(statement, "payout_status_history", "UPDATE", false);
            assertPrivilege(statement, "payout_status_history", "DELETE", false);
            assertPrivilege(statement, "commission_reconciliation_runs", "SELECT", true);
            assertPrivilege(statement, "commission_reconciliation_runs", "INSERT", true);
            assertPrivilege(statement, "commission_reconciliation_runs", "UPDATE", true);
            assertPrivilege(statement, "commission_reconciliation_runs", "DELETE", false);
            assertPrivilege(statement, "commission_reconciliation_records", "SELECT", true);
            assertPrivilege(statement, "commission_reconciliation_records", "INSERT", true);
            assertPrivilege(statement, "commission_reconciliation_records", "UPDATE", true);
            assertPrivilege(statement, "commission_reconciliation_records", "DELETE", false);

            assertPrivilege(statement, "outbox_events", "SELECT", true);
            assertPrivilege(statement, "outbox_events", "INSERT", true);
            assertPrivilege(statement, "outbox_events", "UPDATE", true);
            assertPrivilege(statement, "outbox_events", "DELETE", false);

            assertPrivilege(statement, "scheduled_jobs", "SELECT", true);
            assertPrivilege(statement, "scheduled_jobs", "INSERT", true);
            assertPrivilege(statement, "scheduled_jobs", "UPDATE", true);
            assertPrivilege(statement, "scheduled_jobs", "DELETE", false);

            assertPrivilege(statement, "task_runs", "SELECT", true);
            assertPrivilege(statement, "task_runs", "INSERT", true);
            assertPrivilege(statement, "task_runs", "UPDATE", true);
            assertPrivilege(statement, "task_runs", "DELETE", false);

            // 4.12.1 audit extension: append-only for the application.
            assertPrivilege(statement, "audit_logs", "SELECT", true);
            assertPrivilege(statement, "audit_logs", "INSERT", true);
            assertPrivilege(statement, "audit_logs", "UPDATE", false);
            assertPrivilege(statement, "audit_logs", "DELETE", false);

            // 4.11 Integration Hub (grants backfilled with 4.12): catalog read-only, tenant tables CRUD-less.
            assertPrivilege(statement, "integration_providers", "SELECT", true);
            assertPrivilege(statement, "integration_providers", "INSERT", false);
            assertPrivilege(statement, "integration_providers", "UPDATE", false);
            assertPrivilege(statement, "integration_providers", "DELETE", false);

            assertPrivilege(statement, "integration_connections", "SELECT", true);
            assertPrivilege(statement, "integration_connections", "INSERT", true);
            assertPrivilege(statement, "integration_connections", "UPDATE", true);
            assertPrivilege(statement, "integration_connections", "DELETE", false);

            assertPrivilege(statement, "integration_credentials", "SELECT", true);
            assertPrivilege(statement, "integration_credentials", "INSERT", true);
            assertPrivilege(statement, "integration_credentials", "UPDATE", true);
            assertPrivilege(statement, "integration_credentials", "DELETE", false);

            assertPrivilege(statement, "integration_oauth_states", "SELECT", true);
            assertPrivilege(statement, "integration_oauth_states", "INSERT", true);
            assertPrivilege(statement, "integration_oauth_states", "UPDATE", true);
            assertPrivilege(statement, "integration_oauth_states", "DELETE", false);

            assertPrivilege(statement, "integration_sync_runs", "SELECT", true);
            assertPrivilege(statement, "integration_sync_runs", "INSERT", true);
            assertPrivilege(statement, "integration_sync_runs", "UPDATE", true);
            assertPrivilege(statement, "integration_sync_runs", "DELETE", false);

            assertPrivilege(statement, "integration_webhook_endpoints", "SELECT", true);
            assertPrivilege(statement, "integration_webhook_endpoints", "INSERT", true);
            assertPrivilege(statement, "integration_webhook_endpoints", "UPDATE", true);
            assertPrivilege(statement, "integration_webhook_endpoints", "DELETE", false);

            assertPrivilege(statement, "integration_webhook_deliveries", "SELECT", true);
            assertPrivilege(statement, "integration_webhook_deliveries", "INSERT", true);
            assertPrivilege(statement, "integration_webhook_deliveries", "UPDATE", true);
            assertPrivilege(statement, "integration_webhook_deliveries", "DELETE", false);

            // 4.12.2 notifications: tenant tables SELECT/INSERT/UPDATE; templates read-only.
            assertPrivilege(statement, "notifications", "SELECT", true);
            assertPrivilege(statement, "notifications", "INSERT", true);
            assertPrivilege(statement, "notifications", "UPDATE", true);
            assertPrivilege(statement, "notifications", "DELETE", false);

            assertPrivilege(statement, "notification_preferences", "SELECT", true);
            assertPrivilege(statement, "notification_preferences", "INSERT", true);
            assertPrivilege(statement, "notification_preferences", "UPDATE", true);
            assertPrivilege(statement, "notification_preferences", "DELETE", false);

            assertPrivilege(statement, "notification_templates", "SELECT", true);
            assertPrivilege(statement, "notification_templates", "INSERT", false);
            assertPrivilege(statement, "notification_templates", "UPDATE", false);
            assertPrivilege(statement, "notification_templates", "DELETE", false);

            assertPrivilege(statement, "notification_deliveries", "SELECT", true);
            assertPrivilege(statement, "notification_deliveries", "INSERT", true);
            assertPrivilege(statement, "notification_deliveries", "UPDATE", true);
            assertPrivilege(statement, "notification_deliveries", "DELETE", false);

            assertPrivilege(statement, "system_alert_channels", "SELECT", true);
            assertPrivilege(statement, "system_alert_channels", "INSERT", true);
            assertPrivilege(statement, "system_alert_channels", "UPDATE", true);
            assertPrivilege(statement, "system_alert_channels", "DELETE", false);

            // 4.12.5 usage records: append-only (SELECT, INSERT).
            assertPrivilege(statement, "usage_records", "SELECT", true);
            assertPrivilege(statement, "usage_records", "INSERT", true);
            assertPrivilege(statement, "usage_records", "UPDATE", false);
            assertPrivilege(statement, "usage_records", "DELETE", false);

            // 4.8 AI tables: PB-3 retention cleanup prerequisite (2027-01-02) grants DELETE on exactly four
            // tables. agent_runs / agent_task_outbox keep UPDATE (state transitions) and gain DELETE;
            // agent_run_steps / model_usage_records stay append-only for the app (no UPDATE) and gain DELETE.
            // Every other AI table intentionally keeps no DELETE (only UPDATE/append-only/SELECT as before).
            assertPrivilege(statement, "agent_runs", "SELECT", true);
            assertPrivilege(statement, "agent_runs", "INSERT", true);
            assertPrivilege(statement, "agent_runs", "UPDATE", true);
            assertPrivilege(statement, "agent_runs", "DELETE", true);
            assertPrivilege(statement, "agent_task_outbox", "SELECT", true);
            assertPrivilege(statement, "agent_task_outbox", "INSERT", true);
            assertPrivilege(statement, "agent_task_outbox", "UPDATE", true);
            assertPrivilege(statement, "agent_task_outbox", "DELETE", true);
            assertPrivilege(statement, "agent_run_steps", "SELECT", true);
            assertPrivilege(statement, "agent_run_steps", "INSERT", true);
            assertPrivilege(statement, "agent_run_steps", "UPDATE", false);
            assertPrivilege(statement, "agent_run_steps", "DELETE", true);
            assertPrivilege(statement, "model_usage_records", "SELECT", true);
            assertPrivilege(statement, "model_usage_records", "INSERT", true);
            assertPrivilege(statement, "model_usage_records", "UPDATE", false);
            assertPrivilege(statement, "model_usage_records", "DELETE", true);
            assertPrivilege(statement, "agent_tasks", "UPDATE", true);
            assertPrivilege(statement, "agent_tasks", "DELETE", false);
            assertPrivilege(statement, "agent_approvals", "UPDATE", true);
            assertPrivilege(statement, "agent_approvals", "DELETE", false);
            assertPrivilege(statement, "ai_decisions", "UPDATE", true);
            assertPrivilege(statement, "ai_decisions", "DELETE", false);
            assertPrivilege(statement, "ai_decision_events", "UPDATE", false);
            assertPrivilege(statement, "ai_decision_events", "DELETE", false);
            assertPrivilege(statement, "ai_decision_evaluations", "UPDATE", false);
            assertPrivilege(statement, "ai_decision_evaluations", "DELETE", false);
            assertPrivilege(statement, "agents", "UPDATE", true);
            assertPrivilege(statement, "agents", "DELETE", false);
            assertPrivilege(statement, "agent_version_tools", "DELETE", false);
            assertPrivilege(statement, "prompt_versions", "DELETE", false);
            assertPrivilege(statement, "agent_tools", "SELECT", true);
            assertPrivilege(statement, "agent_tools", "INSERT", false);
            assertPrivilege(statement, "agent_tools", "DELETE", false);
            assertPrivilege(statement, "model_pricing", "SELECT", true);
            assertPrivilege(statement, "model_pricing", "DELETE", false);
            assertPrivilege(statement, "action_policies", "SELECT", true);
            assertPrivilege(statement, "action_policies", "DELETE", false);

            // 4.10 analytics: metrics fully managed (window recompute deletes rows);
            // refresh runs and reporting settings SELECT/INSERT/UPDATE.
            assertPrivilege(statement, "daily_metrics", "SELECT", true);
            assertPrivilege(statement, "daily_metrics", "INSERT", true);
            assertPrivilege(statement, "daily_metrics", "UPDATE", true);
            assertPrivilege(statement, "daily_metrics", "DELETE", true);
            assertPrivilege(statement, "campaign_metrics", "SELECT", true);
            assertPrivilege(statement, "campaign_metrics", "INSERT", true);
            assertPrivilege(statement, "campaign_metrics", "UPDATE", true);
            assertPrivilege(statement, "campaign_metrics", "DELETE", true);
            assertPrivilege(statement, "metric_refresh_runs", "SELECT", true);
            assertPrivilege(statement, "metric_refresh_runs", "INSERT", true);
            assertPrivilege(statement, "metric_refresh_runs", "UPDATE", true);
            assertPrivilege(statement, "metric_refresh_runs", "DELETE", false);
            assertPrivilege(statement, "workspace_reporting_settings", "SELECT", true);
            assertPrivilege(statement, "workspace_reporting_settings", "INSERT", true);
            assertPrivilege(statement, "workspace_reporting_settings", "UPDATE", true);
            assertPrivilege(statement, "workspace_reporting_settings", "DELETE", false);
            assertPrivilege(statement, "export_jobs", "SELECT", true);
            assertPrivilege(statement, "export_jobs", "INSERT", true);
            assertPrivilege(statement, "export_jobs", "UPDATE", true);
            assertPrivilege(statement, "export_jobs", "DELETE", false);
            assertPrivilege(statement, "metric_anomalies", "SELECT", true);
            assertPrivilege(statement, "metric_anomalies", "INSERT", true);
            assertPrivilege(statement, "metric_anomalies", "UPDATE", true);
            assertPrivilege(statement, "metric_anomalies", "DELETE", false);
            assertPrivilege(statement, "revenue_metrics", "SELECT", true);
            assertPrivilege(statement, "revenue_metrics", "INSERT", true);
            assertPrivilege(statement, "revenue_metrics", "UPDATE", true);
            assertPrivilege(statement, "revenue_metrics", "DELETE", true);
            assertPrivilege(
                    statement,
                    "flyway_schema_history",
                    "SELECT",
                    true
            );
            assertPrivilege(
                    statement,
                    "flyway_schema_history",
                    "INSERT",
                    false
            );
            assertPrivilege(
                    statement,
                    "flyway_schema_history",
                    "UPDATE",
                    false
            );
            assertPrivilege(
                    statement,
                    "flyway_schema_history",
                    "DELETE",
                    false
            );
        }
    }

    private void assertPrivilege(
            Statement statement,
            String table,
            String privilege,
            boolean expected
    ) throws SQLException {

        String sql = "SELECT has_table_privilege("
                + "current_user, "
                + "'public." + table + "', "
                + "'" + privilege + "')";

        try (ResultSet result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            assertEquals(
                    expected,
                    result.getBoolean(1),
                    table + " " + privilege + " privilege mismatch"
            );
        }
    }

    private void assertAppCannotCreateObjects() throws SQLException {
        try (Connection connection = openAppConnection();
             Statement statement = connection.createStatement()) {

            assertFalse(
                    hasSchemaPrivilege(connection, "CREATE"),
                    "App must not have CREATE on public schema"
            );

            assertThrows(
                    SQLException.class,
                    () -> statement.execute(
                            "CREATE TABLE public.app_permission_probe "
                                    + "(id INTEGER)"
                    )
            );
        }
    }

    private boolean hasSchemaPrivilege(
            Connection connection,
            String privilege
    ) throws SQLException {

        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT has_schema_privilege("
                             + "current_user, 'public', '"
                             + privilege + "')"
             )) {

            assertTrue(result.next());
            return result.getBoolean(1);
        }
    }

    private void assertSequencePrivilegesRevoked() throws SQLException {
        try (Connection connection = openAppConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT "
                             + "has_sequence_privilege(current_user, "
                             + "'public." + PROBE_SEQUENCE + "', 'USAGE'), "
                             + "has_sequence_privilege(current_user, "
                             + "'public." + PROBE_SEQUENCE + "', 'SELECT'), "
                             + "has_sequence_privilege(current_user, "
                             + "'public." + PROBE_SEQUENCE + "', 'UPDATE')"
             )) {

            assertTrue(result.next());
            assertFalse(result.getBoolean(1));
            assertFalse(result.getBoolean(2));
            assertFalse(result.getBoolean(3));
        }
    }

    private void assertObjectOwner(String table, String expectedOwner)
            throws SQLException {

        try (Connection connection = openAdminConnection();
             var statement = connection.prepareStatement("""
                     SELECT pg_get_userbyid(c.relowner)
                     FROM pg_class c
                     JOIN pg_namespace n ON n.oid = c.relnamespace
                     WHERE n.nspname = 'public'
                       AND c.relname = ?
                       AND c.relkind IN ('r', 'p')
                     """)) {

            statement.setString(1, table);

            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(expectedOwner, result.getString(1));
                assertFalse(result.next());
            }
        }
    }

    private Connection openAdminConnection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private Connection openAppConnection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                APP_ROLE,
                APP_PASSWORD
        );
    }
}
