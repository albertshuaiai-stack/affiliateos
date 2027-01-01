package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.AnalyticsFormulaVersion;
import com.affiliateos.backend.analytics.domain.MetricRefreshRun;
import com.affiliateos.backend.analytics.domain.RefreshSourceScope;
import com.affiliateos.backend.analytics.domain.RefreshTriggerType;
import com.affiliateos.backend.analytics.infrastructure.MetricRefreshRunRepository;
import com.affiliateos.backend.automation.api.TaskContext;
import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.api.TaskResult;
import com.affiliateos.backend.automation.api.TaskStatus;
import com.affiliateos.backend.automation.application.ScheduledJobCatalogService;
import com.affiliateos.backend.automation.application.ScheduledJobMaterializer;
import com.affiliateos.backend.automation.application.TaskHandlerRegistry;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 4.10.7: background refresh scheduling - built-in Spring scheduler
 * (incremental window for active workspaces) and the 4.9 linkage
 * (taskType analytics.metric_refresh: catalog job -> materializer task run ->
 * handler -> SCHEDULED_INCREMENTAL refresh run). SCHEDULED runs have
 * requested_by = null and no audit row (design §6); every trigger creates a
 * new run; an active (QUEUED/RUNNING) run makes the trigger skip (ACTIVE_RUN);
 * the handler idempotency key task:{taskRunId} makes retries IDEMPOTENT.
 */
@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.analytics.refresh.enabled=false",
        "affiliateos.analytics.refresh.window-days=2"
})
@Testcontainers
class AnalyticsRefreshSchedulingPostgresIntegrationTests {

    private static final String CUSTOMER_ID = "8562996950";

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
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private WorkspaceLookup workspaceLookup;

    @Autowired
    private AnalyticsRefreshScheduler scheduler;

    @Autowired
    private AnalyticsScheduledRefreshService refreshService;

    @Autowired
    private AnalyticsMetricRefreshTaskHandler taskHandler;

    @Autowired
    private TaskHandlerRegistry taskHandlerRegistry;

    @Autowired
    private ScheduledJobCatalogService catalogService;

    @Autowired
    private ScheduledJobMaterializer materializer;

    @Autowired
    private MetricRefreshRunRepository runRepository;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void shouldRefreshIncrementalWindowForActiveWorkspacesViaBuiltInScheduler() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate yesterday = today.minusDays(1);
        LocalDate dayBefore = today.minusDays(2);
        Workspace workspace = createWorkspace("sched-main");
        UUID ws = workspace.getId();
        seedGraph(ws, "ext-sched");
        insertMetric(ws, "ext-sched", dayBefore, 800, 40, "80.00");
        insertMetric(ws, "ext-sched", yesterday, 1000, 50, "100.00");

        assertTrue(workspaceLookup.listActiveWorkspaceIds().contains(ws));

        int refreshed = scheduler.runScheduledRefresh();
        assertTrue(refreshed >= 1, "scheduler should refresh the active workspace");
        assertEquals(1, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws));
        assertEquals("SCHEDULED_INCREMENTAL", str(
                "SELECT trigger_type FROM metric_refresh_runs WHERE workspace_id = ?", ws));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT requested_by FROM metric_refresh_runs WHERE workspace_id = ?", UUID.class, ws));
        assertEquals("SUCCEEDED", str("SELECT status FROM metric_refresh_runs WHERE workspace_id = ?", ws));
        assertEquals(dayBefore.toString(), str(
                "SELECT window_from::text FROM metric_refresh_runs WHERE workspace_id = ?", ws));
        assertEquals(yesterday.toString(), str(
                "SELECT window_to::text FROM metric_refresh_runs WHERE workspace_id = ?", ws));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ? AND days_total = 2 AND days_succeeded = 2",
                ws));
        assertEquals(2, count(
                "SELECT COUNT(*) FROM daily_metrics WHERE workspace_id = ? AND metric_date IN (?, ?)",
                ws, dayBefore, yesterday));
        // scheduled refresh: no audit row (design §6: run table only; requested_by null)
        assertEquals(0, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_REFRESH_REQUESTED'", ws));

        // next tick refreshes again: each background trigger is a new snapshot
        assertTrue(scheduler.runScheduledRefresh() >= 1);
        assertEquals(2, count(
                "SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ? AND trigger_type = 'SCHEDULED_INCREMENTAL' AND status = 'SUCCEEDED'",
                ws));
    }

    @Test
    void shouldRunAnalyticsRefreshThrough4_9ScheduledTask() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate yesterday = today.minusDays(1);
        LocalDate dayBefore = today.minusDays(2);
        Workspace workspace = createWorkspace("sched-task");
        UUID ws = workspace.getId();
        seedGraph(ws, "ext-task");
        insertMetric(ws, "ext-task", dayBefore, 800, 40, "80.00");
        insertMetric(ws, "ext-task", yesterday, 1000, 50, "100.00");

        Optional<TaskHandler> registered = taskHandlerRegistry.find("analytics.metric_refresh");
        assertTrue(registered.isPresent());
        assertTrue(registered.get().descriptor().idempotent());
        assertEquals("analytics.metric_refresh", registered.get().descriptor().taskType());

        // 4.9 catalog: ensure creates the system jobs for handlers that are registered
        // (analytics.metric_refresh + tracking.reconciliation.recompute in this context)
        assertEquals(2, catalogService.ensureJobsForWorkspace(ws));
        assertEquals(0, catalogService.ensureJobsForWorkspace(ws));
        Map<String, Object> job = jdbcTemplate.queryForMap(
                "SELECT id, task_type, cron_expression, timezone, misfire_policy, status FROM scheduled_jobs "
                        + "WHERE workspace_id = ? AND task_key = 'sys.analytics.metric_refresh'", ws);
        assertEquals("analytics.metric_refresh", job.get("task_type"));
        assertEquals("0 */15 * * * *", job.get("cron_expression"));
        assertEquals("UTC", job.get("timezone"));
        assertEquals("SKIP", job.get("misfire_policy"));
        assertEquals("ACTIVE", job.get("status"));
        UUID jobId = (UUID) job.get("id");

        // make the job due (5 s in the past: inside the misfire grace window so the due trigger is not skipped)
        jdbcTemplate.update(
                "UPDATE scheduled_jobs SET next_run_at = now() - interval '5 seconds' WHERE id = ?", jobId);
        ScheduledJobMaterializer.MaterializeResult materialized = materializer.materializeOnce();
        assertTrue(materialized.runsCreated() >= 1);
        UUID taskRunId = jdbcTemplate.queryForObject(
                "SELECT id FROM task_runs WHERE workspace_id = ? AND task_type = 'analytics.metric_refresh' "
                        + "ORDER BY created_at DESC LIMIT 1", UUID.class, ws);
        assertEquals("PENDING", str("SELECT status FROM task_runs WHERE id = ?", taskRunId));
        assertEquals("SCHEDULE", str("SELECT trigger FROM task_runs WHERE id = ?", taskRunId));
        assertEquals(jobId, jdbcTemplate.queryForObject(
                "SELECT scheduled_job_id FROM task_runs WHERE id = ?", UUID.class, taskRunId));
        String taskKey = str("SELECT idempotency_key FROM task_runs WHERE id = ?", taskRunId);

        // execute the handler the way the 4.9 worker would
        TaskContext context = new TaskContext(taskRunId, ws, "analytics.metric_refresh",
                jsonMapper.createObjectNode(), 1, 3, Instant.now().plusSeconds(600), taskKey);
        TaskResult result = taskHandler.execute(context);
        assertEquals(TaskStatus.SUCCEEDED, result.status());
        assertEquals("SUCCEEDED", result.outputSummary().get("status").asString());
        assertEquals(dayBefore.toString(), result.outputSummary().get("windowFrom").asString());
        assertEquals(yesterday.toString(), result.outputSummary().get("windowTo").asString());
        assertEquals(2, result.outputSummary().get("daysTotal").asInt());
        UUID runId = UUID.fromString(result.outputSummary().get("runId").asString());

        assertEquals("SCHEDULED_INCREMENTAL", str("SELECT trigger_type FROM metric_refresh_runs WHERE id = ?", runId));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT requested_by FROM metric_refresh_runs WHERE id = ?", UUID.class, runId));
        assertEquals("SUCCEEDED", str("SELECT status FROM metric_refresh_runs WHERE id = ?", runId));
        assertEquals(dayBefore.toString(), str("SELECT window_from::text FROM metric_refresh_runs WHERE id = ?", runId));
        assertEquals(yesterday.toString(), str("SELECT window_to::text FROM metric_refresh_runs WHERE id = ?", runId));
        assertEquals("task:" + taskRunId, str("SELECT idempotency_key FROM metric_refresh_runs WHERE id = ?", runId));
        assertEquals(1, count("SELECT COUNT(*) FROM daily_metrics WHERE workspace_id = ? AND metric_date = ?", ws, yesterday));
        assertEquals(0, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_REFRESH_REQUESTED'", ws));

        // task retry (same taskRunId) reuses the run and is SKIPPED as IDEMPOTENT
        TaskResult retry = taskHandler.execute(context);
        assertEquals(TaskStatus.SKIPPED, retry.status());
        assertEquals("IDEMPOTENT", retry.outputSummary().get("reason").asString());
        assertEquals(1, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws));

        // explicit windowDays=1 -> only yesterday
        TaskResult oneDay = taskHandler.execute(new TaskContext(UUID.randomUUID(), ws, "analytics.metric_refresh",
                jsonMapper.valueToTree(Map.of("windowDays", 1)), 1, 3,
                Instant.now().plusSeconds(600), "task:manual-1"));
        assertEquals(TaskStatus.SUCCEEDED, oneDay.status());
        assertEquals(yesterday.toString(), oneDay.outputSummary().get("windowFrom").asString());
        assertEquals(yesterday.toString(), oneDay.outputSummary().get("windowTo").asString());
        assertEquals(1, oneDay.outputSummary().get("daysTotal").asInt());
        assertEquals(2, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws));

        // config validation + invalid config mapping
        assertThrows(IllegalArgumentException.class, () ->
                taskHandlerRegistry.validateConfig("analytics.metric_refresh", jsonMapper.valueToTree(Map.of("windowDays", 0))));
        assertThrows(IllegalArgumentException.class, () ->
                taskHandlerRegistry.validateConfig("analytics.metric_refresh", jsonMapper.valueToTree(Map.of("dateFrom", "2026-12-29"))));
        assertThrows(IllegalArgumentException.class, () ->
                taskHandlerRegistry.validateConfig("analytics.metric_refresh",
                        jsonMapper.valueToTree(Map.of("dateFrom", "2026-12-30", "dateTo", "2026-12-29"))));
        TaskResult invalid = taskHandler.execute(new TaskContext(UUID.randomUUID(), ws, "analytics.metric_refresh",
                jsonMapper.valueToTree(Map.of("windowDays", 99)), 1, 3,
                Instant.now().plusSeconds(600), "task:bad"));
        assertEquals(TaskStatus.FAILED, invalid.status());
        assertEquals("INVALID_CONFIG", invalid.errorCode());
        assertFalse(invalid.retryable());
        assertEquals(2, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws));
    }

    @Test
    void shouldSkipWhenActiveRunExistsOrWorkspaceInactive() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate yesterday = today.minusDays(1);
        Workspace workspace = createWorkspace("sched-active");
        UUID ws = workspace.getId();
        seedGraph(ws, "ext-active");
        MetricRefreshRun active = MetricRefreshRun.queued(ws,
                RefreshTriggerType.SCHEDULED_INCREMENTAL, RefreshSourceScope.ALL,
                yesterday, yesterday, AnalyticsFormulaVersion.CURRENT, null, "active-key-1", Instant.now());
        runRepository.saveAndFlush(active);
        assertEquals(1, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws));

        // handler: an active run blocks a new one
        TaskResult skipped = taskHandler.execute(new TaskContext(UUID.randomUUID(), ws, "analytics.metric_refresh",
                jsonMapper.valueToTree(Map.of("windowDays", 1)), 1, 3,
                Instant.now().plusSeconds(600), "task:skip"));
        assertEquals(TaskStatus.SKIPPED, skipped.status());
        assertEquals("ACTIVE_RUN", skipped.outputSummary().get("reason").asString());
        assertEquals(1, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws));

        // scheduler: same skip
        scheduler.runScheduledRefresh();
        assertEquals(1, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws));
        assertEquals("QUEUED", str("SELECT status FROM metric_refresh_runs WHERE workspace_id = ?", ws));

        // suspended workspace: not listed as active, handler skips, scheduler ignores it
        Workspace suspended = createWorkspace("sched-suspended");
        suspended.suspend();
        workspaceRepository.saveAndFlush(suspended);
        assertFalse(workspaceLookup.listActiveWorkspaceIds().contains(suspended.getId()));
        TaskResult inactive = taskHandler.execute(new TaskContext(UUID.randomUUID(), suspended.getId(),
                "analytics.metric_refresh", jsonMapper.createObjectNode(), 1, 3,
                Instant.now().plusSeconds(600), "task:inactive"));
        assertEquals(TaskStatus.SKIPPED, inactive.status());
        assertEquals("WORKSPACE_INACTIVE", inactive.outputSummary().get("reason").asString());
        scheduler.runScheduledRefresh();
        assertEquals(0, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", suspended.getId()));
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace("ANALYTICS " + prefix, prefix + "-" + UUID.randomUUID()));
    }

    private void seedGraph(UUID workspaceId, String externalCampaignId) {
        UUID networkAccountId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO network_accounts (id, workspace_id, network_id, label) "
                        + "VALUES (?, ?, (SELECT id FROM affiliate_networks WHERE code = 'bonusarrive'), ?)",
                networkAccountId, workspaceId, "BonusArrive " + externalCampaignId);
        UUID programId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO programs (id, workspace_id, network_account_id, name) VALUES (?, ?, ?, 'Patchology')",
                programId, workspaceId, networkAccountId);
        UUID offerId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO offers (id, workspace_id, program_id, name, landing_url, tracking_url, currency) "
                        + "VALUES (?, ?, ?, 'Patchology Offer', 'https://example.test/landing', 'https://example.test/track?ad=1', 'USD')",
                offerId, workspaceId, programId);
        UUID campaignId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO campaigns (id, workspace_id, traffic_source_id, offer_id, name, code, country) "
                        + "VALUES (?, ?, (SELECT id FROM traffic_sources WHERE code = 'GOOGLE_ADS'), ?, 'Sched Campaign', ?, 'US')",
                campaignId, workspaceId, offerId, "c" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        jdbcTemplate.update(
                "INSERT INTO traffic_source_accounts (workspace_id, traffic_source, external_account_id, name, currency, timezone) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, 'Google Ads Main', 'CNY', 'Asia/Shanghai')",
                workspaceId, CUSTOMER_ID);
        jdbcTemplate.update(
                "INSERT INTO campaign_ad_mappings (workspace_id, traffic_source, external_account_id, external_campaign_id, campaign_id, offer_id, country) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, ?, ?, ?, 'US')",
                workspaceId, CUSTOMER_ID, externalCampaignId, campaignId, offerId);
    }

    private void insertMetric(
            UUID workspaceId,
            String externalCampaignId,
            LocalDate day,
            long impressions,
            long clicks,
            String cost
    ) {
        jdbcTemplate.update(
                "INSERT INTO google_ads_daily_metrics (workspace_id, google_ads_customer_id, google_ads_campaign_id, "
                        + "report_date, impressions, clicks, cost, currency) VALUES (?, ?, ?, ?, ?, ?, ?, 'CNY')",
                workspaceId, CUSTOMER_ID, externalCampaignId, day, impressions, clicks, new BigDecimal(cost));
    }

    private String str(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private int count(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
    }
}
