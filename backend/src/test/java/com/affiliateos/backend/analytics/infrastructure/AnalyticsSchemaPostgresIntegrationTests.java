package com.affiliateos.backend.analytics.infrastructure;

import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class AnalyticsSchemaPostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_test")
                    .withUsername("affiliateos_test")
                    .withPassword("affiliateos_test")
                    .withInitScript("db/init/create-affiliateos-app-role.sql");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldEnforceDailyMetricGrainAndChecks() {
        UUID workspaceId = workspace("daily");

        insertDaily(workspaceId, "CNY", null);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertDaily(workspaceId, "CNY", null));

        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        "INSERT INTO daily_metrics (workspace_id, metric_date, currency, cost_amount, formula_version, refreshed_at) "
                                + "VALUES (?, DATE '2026-12-29', 'USD', -1, 'v2', now())", workspaceId));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        "INSERT INTO daily_metrics (workspace_id, metric_date, currency, formula_version, refreshed_at) "
                                + "VALUES (?, DATE '2026-12-29', 'cny', 'v2', now())", workspaceId));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        "INSERT INTO daily_metrics (workspace_id, metric_date, currency, formula_version, refreshed_at) "
                                + "VALUES (?, DATE '2026-12-29', 'EUR', ' ', now())", workspaceId));
    }

    @Test
    void shouldTreatNullDimensionsAsEqualInCampaignMetricGrain() {
        UUID workspaceId = workspace("campaign");

        insertCampaign(workspaceId);
        assertThrows(DataIntegrityViolationException.class, () -> insertCampaign(workspaceId));

        UUID campaignId = UUID.randomUUID();
        insertCampaignWithCampaign(workspaceId, campaignId, "GOOGLE_ADS");
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        "INSERT INTO campaign_metrics (workspace_id, metric_date, currency, campaign_id, channel, formula_version, refreshed_at) "
                                + "VALUES (?, DATE '2026-12-29', 'CNY', ?, 'GOOGLE_ADS', 'v2', now())",
                        workspaceId, campaignId));
        jdbcTemplate.update(
                "INSERT INTO campaign_metrics (workspace_id, metric_date, currency, campaign_id, channel, formula_version, refreshed_at) "
                        + "VALUES (?, DATE '2026-12-29', 'USD', ?, 'GOOGLE_ADS', 'v2', now())",
                workspaceId, campaignId);
    }

    @Test
    void shouldAllowOnlyOneActiveRefreshRunPerWorkspaceAndEnforceIdempotency() {
        UUID workspaceId = workspace("runs");

        insertRun(workspaceId, "QUEUED", "key-1");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertRun(workspaceId, "RUNNING", null));

        jdbcTemplate.update(
                "UPDATE metric_refresh_runs SET status = 'RUNNING' WHERE workspace_id = ?", workspaceId);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertRun(workspaceId, "QUEUED", null));

        jdbcTemplate.update(
                "UPDATE metric_refresh_runs SET status = 'SUCCEEDED', finished_at = now() WHERE workspace_id = ?",
                workspaceId);
        assertThrows(DataIntegrityViolationException.class,
                () -> insertRun(workspaceId, "SUCCEEDED", "key-1"));

        UUID secondRunId = insertRun(workspaceId, "QUEUED", "key-2");
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        "UPDATE metric_refresh_runs SET status = 'SUCCEEDED', days_total = 5, days_succeeded = 1, days_failed = 1 "
                                + "WHERE id = ?", secondRunId));
    }

    @Test
    void shouldValidateReportingSettingsAndSeedAnalyticsPermissions() {
        UUID workspaceId = workspace("settings");
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        "INSERT INTO workspace_reporting_settings (workspace_id, week_start) VALUES (?, 0)", workspaceId));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        "INSERT INTO workspace_reporting_settings (workspace_id, display_timezone) VALUES (?, ' ')",
                        workspaceId));
        jdbcTemplate.update(
                "INSERT INTO workspace_reporting_settings (workspace_id, display_timezone, week_start) VALUES (?, 'Asia/Shanghai', 7)",
                workspaceId);

        Integer ownerAdminGrants = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM role_permissions rp
                JOIN roles r ON r.id = rp.role_id
                JOIN permissions p ON p.id = rp.permission_id
                WHERE r.code IN ('OWNER', 'ADMIN')
                  AND p.code IN ('analytics:read', 'analytics:export', 'analytics:manage')
                """, Integer.class);
        assertEquals(6, ownerAdminGrants);
        Integer memberGrants = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM role_permissions rp
                JOIN roles r ON r.id = rp.role_id
                JOIN permissions p ON p.id = rp.permission_id
                WHERE r.code = 'MEMBER'
                  AND p.code IN ('analytics:read', 'analytics:export', 'analytics:manage')
                """, Integer.class);
        assertEquals(0, memberGrants);
    }

    private void insertDaily(UUID workspaceId, String currency, String flags) {
        jdbcTemplate.update(
                "INSERT INTO daily_metrics (workspace_id, metric_date, currency, formula_version, refreshed_at) "
                        + "VALUES (?, DATE '2026-12-29', ?, 'v2', now())", workspaceId, currency);
    }

    private void insertCampaign(UUID workspaceId) {
        jdbcTemplate.update(
                "INSERT INTO campaign_metrics (workspace_id, metric_date, currency, formula_version, refreshed_at) "
                        + "VALUES (?, DATE '2026-12-29', 'CNY', 'v2', now())", workspaceId);
    }

    private void insertCampaignWithCampaign(UUID workspaceId, UUID campaignId, String channel) {
        jdbcTemplate.update(
                "INSERT INTO campaign_metrics (workspace_id, metric_date, currency, campaign_id, channel, formula_version, refreshed_at) "
                        + "VALUES (?, DATE '2026-12-29', 'CNY', ?, ?, 'v2', now())",
                workspaceId, campaignId, channel);
    }

    private UUID insertRun(UUID workspaceId, String status, String idempotencyKey) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO metric_refresh_runs (workspace_id, trigger_type, source_scope, window_from, window_to, status, formula_version, idempotency_key) "
                        + "VALUES (?, 'MANUAL', 'ALL', DATE '2026-12-29', DATE '2026-12-29', ?, 'v2', ?) RETURNING id",
                UUID.class, workspaceId, status, idempotencyKey);
    }

    private UUID workspace(String prefix) {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace("ANALYTICS " + prefix, prefix + "-" + UUID.randomUUID()));
        return workspace.getId();
    }
}
