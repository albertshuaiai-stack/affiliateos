package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunStepRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskOutboxRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionRepository;
import com.affiliateos.backend.ai.infrastructure.ModelUsageRecordRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import io.micrometer.core.instrument.MeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PB-3 observability + retention (real PostgreSQL 16):
 *  - Micrometer counters/gauges on the existing registry (DB backlog collector);
 *  - retention dry-run (counts only, no deletes) and cleanup (only eligible AI
 *    rows; approval-referenced steps, decision-referenced runs, recent rows,
 *    pending outbox, decisions, agent_tasks and audit_logs untouched);
 *  - AI_RETENTION_CLEANUP audit (system actor, no workspace, counts only);
 *  - scheduler is a no-op unless enabled; enabled with dryRun default only counts.
 */
@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class AiMaintenancePostgresIntegrationTests {

    private static final String SHA = "0123456789abcdef".repeat(4);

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
    private JdbcTemplate jdbc;
    @Autowired
    private MeterRegistry meterRegistry;
    @Autowired
    private AiMetricsCollector metricsCollector;
    @Autowired
    private AiMetrics metrics;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private ModelUsageRecordRepository usageRepository;
    @Autowired
    private AgentRunStepRepository stepRepository;
    @Autowired
    private AgentTaskOutboxRepository outboxRepository;
    @Autowired
    private AgentRunRepository runRepository;
    @Autowired
    private AiDecisionRepository decisionRepository;
    @Autowired
    private AgentApprovalRepository approvalRepository;
    @Autowired
    private AuditLogService auditLogService;
    @Autowired
    private Clock clock;
    @Autowired
    private WorkspaceRepository workspaceRepository;
    @Autowired
    private UserAccountRepository userAccountRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void metricsCountersAndCollectorGauges() {
        // Counters on the shared registry.
        io.micrometer.core.instrument.Counter existing = meterRegistry.find("ai.callback.requests")
                .tag("outcome", "SUCCEEDED").counter();
        double before = existing == null ? 0.0 : existing.count();
        metrics.callback("SUCCEEDED");
        assertEquals(before + 1, meterRegistry.get("ai.callback.requests").tag("outcome", "SUCCEEDED")
                .counter().count(), 0.0001);
        metrics.toolCall("analytics.get_overview", "EXECUTED");
        metrics.dispatch("DELIVERED");
        metrics.decision("CREATED");
        metrics.usage("mock", "gpt-test", 15);
        metrics.retentionRun("DRY_RUN");
        metrics.retentionDeleted("agent_run_steps", 2);
        assertEquals(1.0, meterRegistry.get("ai.tool.calls").tag("tool", "analytics.get_overview")
                .tag("outcome", "EXECUTED").counter().count(), 0.0001);
        assertEquals(1.0, meterRegistry.get("ai.dispatch.events").tag("outcome", "DELIVERED").counter().count(), 0.0001);
        assertEquals(1.0, meterRegistry.get("ai.decision.events").tag("outcome", "CREATED").counter().count(), 0.0001);
        assertEquals(15.0, meterRegistry.get("ai.usage.tokens").tag("provider", "mock").tag("model", "gpt-test")
                .counter().count(), 0.0001);
        assertEquals(1.0, meterRegistry.get("ai.usage.records").tag("provider", "mock").tag("model", "gpt-test")
                .counter().count(), 0.0001);
        assertEquals(1.0, meterRegistry.get("ai.retention.runs").tag("outcome", "DRY_RUN").counter().count(), 0.0001);
        assertEquals(2.0, meterRegistry.get("ai.retention.deleted.rows").tag("table", "agent_run_steps")
                .counter().count(), 0.0001);
        metrics.retentionDuration(java.time.Duration.ofMillis(5));
        assertEquals(1L, meterRegistry.get("ai.retention.duration").timer().count());

        // DB backlog gauges: seed one old pending outbox event, one old RUNNING run, one pending approval.
        Seed seed = seedScenario();
        String old = "now() - interval '10 minutes'";
        jdbc.update("""
                INSERT INTO agent_task_outbox (workspace_id, task_id, event_type, payload, dedupe_key, status,
                    available_at, created_at, updated_at)
                VALUES (?, ?, 'DISPATCH_RUN', '{}'::jsonb, ?, 'PENDING', %s, %s, %s)
                """.formatted(old, old, old), seed.workspaceId(), seed.taskId(), "a".repeat(64));
        jdbc.update("INSERT INTO agent_approvals (workspace_id, action_request_id, action_type, operation_class, "
                + "actor_user_id, target_resource_type, payload, payload_digest, payload_schema_version, "
                + "policy_version, risk_level, expires_at, created_at, updated_at) "
                + "VALUES (?, 'req-gauge', 'campaign.budget.update', 'FINANCIAL_ACTION', ?, 'CAMPAIGN', "
                + "'{}'::jsonb, ?, 'v1', 'v1', 'HIGH', now() + interval '1 hour', " + old + ", " + old + ")",
                seed.workspaceId(), seed.userId(), SHA);

        metricsCollector.refresh();

        assertTrue(meterRegistry.get("ai.outbox.pending").gauge().value() >= 1);
        assertTrue(meterRegistry.get("ai.outbox.pending.oldest.age.seconds").gauge().value() >= 590,
                "oldest pending outbox age should be about 10 minutes");
        assertTrue(meterRegistry.get("ai.runs.running").gauge().value() >= 1);
        assertTrue(meterRegistry.get("ai.runs.running.oldest.age.seconds").gauge().value() >= 590);
        assertTrue(meterRegistry.get("ai.approvals.pending").gauge().value() >= 1);
        assertTrue(meterRegistry.get("ai.approvals.pending.oldest.age.seconds").gauge().value() >= 590);
        assertFalse(Double.isNaN(meterRegistry.get("ai.outbox.pending").gauge().value()));
    }

    @Test
    void retentionDryRunCountsOnlyThenCleanupDeletesOnlyEligibleRows() {
        Seed seed = seedScenario();
        UUID ws = seed.workspaceId();
        UUID user = seed.userId();
        UUID agent = seed.agentId();
        UUID version = seed.versionId();
        UUID task = seed.taskId();

        // Runs: R1 old terminal with no references (eligible), R2 old terminal with a Decision (kept),
        // R3 recent terminal (kept).
        UUID r1 = insertRun(ws, task, version, seed.promptId(), "SUCCEEDED", "now() - interval '200 days'");
        UUID r2 = insertRun(ws, task, version, seed.promptId(), "SUCCEEDED", "now() - interval '200 days'");
        UUID r3 = insertRun(ws, task, version, seed.promptId(), "SUCCEEDED", "now() - interval '1 day'");
        // R4: old terminal run referenced by a task's final_run_id (tasks are never auto-deleted,
        // so their final run is protected too - no dangling task->run reference).
        UUID r4 = insertRun(ws, task, version, seed.promptId(), "SUCCEEDED", "now() - interval '200 days'");
        UUID task2 = jdbc.queryForObject("""
                INSERT INTO agent_tasks (workspace_id, agent_id, agent_version_id, input, context, input_hash,
                    status, requested_by, timeout_seconds, max_tokens, max_cost, started_at)
                VALUES (?, ?, ?, '{}'::jsonb, '{}'::jsonb, ?, 'SUCCEEDED', ?, 300, 1000, 0.5, now() - interval '200 days')
                RETURNING id
                """, UUID.class, ws, agent, version, SHA, user);
        jdbc.update("UPDATE agent_tasks SET final_run_id = ? WHERE id = ?", r4, task2);
        // Steps: free old step (deleted), old step referenced by an old usage row (usage deleted first,
        // then the step), old step referenced by an approval (kept), recent step (kept).
        UUID sFree = insertStep(ws, task, r1, 1, "MODEL_CALL", "now() - interval '200 days'");
        UUID sOldUsage = insertStep(ws, task, r1, 2, "MODEL_CALL", "now() - interval '200 days'");
        UUID sApproval = insertStep(ws, task, r3, 1, "TOOL_CALL", "now() - interval '200 days'");
        UUID sRecent = insertStep(ws, task, r3, 2, "MODEL_CALL", "now() - interval '1 day'");
        jdbc.update("""
                INSERT INTO agent_approvals (workspace_id, action_request_id, action_type, operation_class,
                    actor_user_id, target_resource_type, payload, payload_digest, payload_schema_version,
                    policy_version, risk_level, expires_at, step_id)
                VALUES (?, 'req-old', 'campaign.budget.update', 'FINANCIAL_ACTION', ?, 'CAMPAIGN', '{}'::jsonb,
                        ?, 'v1', 'v1', 'HIGH', now() + interval '1 hour', ?)
                """, ws, user, SHA, sApproval);
        // Usage: two old rows (one bound to an old step), one recent (kept).
        insertUsage(ws, task, r1, "now() - interval '200 days'", null);
        insertUsage(ws, task, r2, "now() - interval '200 days'", sOldUsage);
        insertUsage(ws, task, r3, "now() - interval '1 day'", null);
        // Outbox: one old DELIVERED (deleted), one recent DELIVERED (kept), one old PENDING (kept).
        insertOutbox(ws, task, "DELIVERED", "now() - interval '200 days'", "b".repeat(64));
        insertOutbox(ws, task, "DELIVERED", "now() - interval '1 day'", "c".repeat(64));
        insertOutbox(ws, task, "PENDING", "now() - interval '200 days'", "d".repeat(64));
        // Decision on R2: retained (decisions are never auto-deleted) and keeps its source run.
        insertDecision(ws, user, agent, version, task, r2);
        int tasksBefore = count("SELECT COUNT(*) FROM agent_tasks WHERE workspace_id = ?", ws);

        AiRetentionProperties dryProps = properties(true, true);
        AiRetentionService service = service(dryProps);
        AiRetentionService.Result dry = service.cleanup();
        assertFalse(dry.skipped());
        assertTrue(dry.dryRun());
        assertEquals(2, dry.usageDeleted(), "two old usage rows are eligible");
        assertEquals(1, dry.stepsDeleted(),
                "dry-run counts rows deletable at that moment (the old step bound to an old usage row is "
                        + "still referenced; a real cleanup deletes usage first and frees it in the same run)");
        assertEquals(1, dry.outboxDeleted(), "only the old DELIVERED event");
        assertEquals(0, dry.runsDeleted(),
                "dry-run: R1 still has steps/usage at count time; the real cleanup deletes them first and "
                        + "then R1 becomes eligible in the same run");
        // Dry-run: nothing deleted.
        assertEquals(3, count("SELECT COUNT(*) FROM model_usage_records WHERE workspace_id = ?", ws));
        assertEquals(4, count("SELECT COUNT(*) FROM agent_run_steps WHERE workspace_id = ?", ws));
        assertEquals(3, count("SELECT COUNT(*) FROM agent_task_outbox WHERE workspace_id = ?", ws));
        assertEquals(5, count("SELECT COUNT(*) FROM agent_runs WHERE workspace_id = ?", ws),
                "seed RUNNING run + R1 + R2 + R3 + R4");
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE action = 'AI_RETENTION_CLEANUP' AND metadata->>'dryRun' = 'true'"));
        assertTrue(stepRepository.findById(sFree).isPresent());

        // Cleanup (dryRun=false): deletes exactly the eligible rows.
        AiRetentionProperties props = properties(true, false);
        AiRetentionService cleaner = service(props);
        AiRetentionService.Result cleaned = cleaner.cleanup();
        assertFalse(cleaned.skipped());
        assertFalse(cleaned.dryRun());
        assertEquals(2, cleaned.usageDeleted());
        assertEquals(2, cleaned.stepsDeleted());
        assertEquals(1, cleaned.outboxDeleted());
        assertEquals(1, cleaned.runsDeleted());
        assertEquals(10, cleaned.batches(),
                "batchSize=1: usage(2+1 empty) + steps(2+1) + outbox(1+1) + runs(1+1) = 10 single-row "
                        + "batches, each in its own transaction (every table ends with one empty batch)");

        assertEquals(1, count("SELECT COUNT(*) FROM model_usage_records WHERE workspace_id = ?", ws));
        assertTrue(usageRepository.findByRunIdOrderByOccurredAtAsc(r3).size() == 1);
        assertEquals(0, count("SELECT COUNT(*) FROM agent_run_steps WHERE id = ?", sOldUsage));
        assertEquals(0, count("SELECT COUNT(*) FROM agent_run_steps WHERE id = ?", sFree));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_run_steps WHERE id = ?", sApproval), "approval-referenced step kept");
        assertEquals(1, count("SELECT COUNT(*) FROM agent_run_steps WHERE id = ?", sRecent), "recent step kept");
        assertEquals(0, count("SELECT COUNT(*) FROM agent_runs WHERE id = ?", r1));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_runs WHERE id = ?", r2), "decision-referenced run kept");
        assertEquals(1, count("SELECT COUNT(*) FROM agent_runs WHERE id = ?", r3), "recent run kept");
        assertEquals(1, count("SELECT COUNT(*) FROM agent_runs WHERE id = ?", r4),
                "run referenced by agent_tasks.final_run_id kept (no dangling task->run reference)");
        assertEquals(1, count("SELECT COUNT(*) FROM agent_tasks WHERE id = ? AND final_run_id = ?", task2, r4),
                "the task keeps its final_run_id pointing at an existing run");
        assertEquals(1, count("SELECT COUNT(*) FROM agent_task_outbox WHERE workspace_id = ? AND status = 'DELIVERED'", ws),
                "recent DELIVERED kept");
        assertEquals(1, count("SELECT COUNT(*) FROM agent_task_outbox WHERE workspace_id = ? AND status = 'PENDING'", ws),
                "pending outbox event kept");
        // Never auto-deleted: decisions, agent_tasks, audit_logs.
        assertEquals(1, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ?", ws));
        assertEquals(tasksBefore, count("SELECT COUNT(*) FROM agent_tasks WHERE workspace_id = ?", ws));
        int auditRows = count("SELECT COUNT(*) FROM audit_logs WHERE action = 'AI_RETENTION_CLEANUP'");
        assertEquals(2, auditRows, "each cleanup run is audited, including dry-run");
        Map<String, Object> audit = jdbc.queryForMap(
                "SELECT actor_type, workspace_id, metadata::text AS metadata FROM audit_logs "
                        + "WHERE action = 'AI_RETENTION_CLEANUP' ORDER BY created_at DESC LIMIT 1");
        assertEquals("SYSTEM", audit.get("actor_type"));
        assertEquals(null, audit.get("workspace_id"));
        String metadata = String.valueOf(audit.get("metadata"));
        assertTrue(metadata.contains("\"dryRun\": false") || metadata.contains("\"dryRun\":false"));
        assertTrue(metadata.contains("\"runsDeleted\": 1") || metadata.contains("\"runsDeleted\":1"));
        assertFalse(metadata.contains("campaign.budget.update"), "audit metadata carries counts only");

        // Idempotent: a second run deletes nothing (only the audit row grows).
        AiRetentionService.Result again = cleaner.cleanup();
        assertEquals(0, again.usageDeleted() + again.stepsDeleted() + again.outboxDeleted() + again.runsDeleted());
        assertEquals(auditRows + 1, count("SELECT COUNT(*) FROM audit_logs WHERE action = 'AI_RETENTION_CLEANUP'"));

        // Scheduler is a no-op while disabled; enabled with the default dryRun only counts.
        AiRetentionProperties offProps = new AiRetentionProperties();
        assertFalse(offProps.isEnabled());
        assertTrue(offProps.isDryRun());
        int before = count("SELECT COUNT(*) FROM audit_logs WHERE action = 'AI_RETENTION_CLEANUP'");
        new AiRetentionScheduler(offProps, cleaner).scheduledTick();
        assertEquals(before, count("SELECT COUNT(*) FROM audit_logs WHERE action = 'AI_RETENTION_CLEANUP'"));
        AiRetentionProperties enabledDry = properties(true, true);
        new AiRetentionScheduler(enabledDry, service(enabledDry)).scheduledTick();
        assertEquals(before + 1, count("SELECT COUNT(*) FROM audit_logs WHERE action = 'AI_RETENTION_CLEANUP'"));
    }

    // --------------------------------------------------------------- helpers

    private record Seed(UUID workspaceId, UUID userId, UUID agentId, UUID promptId, UUID versionId, UUID taskId) {
    }

    private AiRetentionProperties properties(boolean enabled, boolean dryRun) {
        AiRetentionProperties props = new AiRetentionProperties();
        props.setEnabled(enabled);
        props.setDryRun(dryRun);
        props.setStepsDays(30);
        props.setUsageDays(30);
        props.setOutboxDoneDays(30);
        props.setRunsDays(60);
        props.setBatchSize(1);
        props.setMaxBatchesPerTable(100);
        props.setMaxRunMillis(60_000L);
        return props;
    }

    private AiRetentionService service(AiRetentionProperties props) {
        return new AiRetentionService(props, transactionManager, usageRepository, stepRepository,
                outboxRepository, runRepository, decisionRepository, auditLogService, clock, metrics);
    }

    private Seed seedScenario() {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace("AI maintenance", "ai-maint-" + UUID.randomUUID()));
        UserAccount account = new UserAccount("maint-" + UUID.randomUUID() + "@example.test",
                "Maintenance User", passwordEncoder.encode("Test-Password-123!"));
        account.markEmailVerified();
        account = userAccountRepository.saveAndFlush(account);
        UUID ws = workspace.getId();
        UUID userId = account.getId();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        UUID agentId = jdbc.queryForObject(
                "INSERT INTO agents (workspace_id, code, name, created_by) VALUES (?, ?, 'Maintenance Agent', ?) RETURNING id",
                UUID.class, ws, "agent_" + suffix, userId);
        UUID promptId = jdbc.queryForObject("""
                INSERT INTO prompt_versions
                    (workspace_id, code, version, name, content, variables, content_hash, status, created_by, published_at)
                VALUES (?, ?, 1, 'Prompt', 'Do {{task}}',
                        '[{"name":"task","required":true,"type":"string"}]'::jsonb, ?, 'PUBLISHED', ?, now())
                RETURNING id
                """, UUID.class, ws, "prompt_" + suffix, SHA, userId);
        UUID versionId = jdbc.queryForObject("""
                INSERT INTO agent_versions
                    (workspace_id, agent_id, version, status, prompt_version_id, model, model_params,
                     input_schema, output_schema, timeout_seconds, max_tokens, max_cost, created_by, published_at)
                VALUES (?, ?, 1, 'PUBLISHED', ?, 'gpt-test', '{}'::jsonb, '{"type":"object"}'::jsonb,
                        '{"type":"object"}'::jsonb, 300, 1000, 0.5, ?, now())
                RETURNING id
                """, UUID.class, ws, agentId, promptId, userId);
        UUID taskId = jdbc.queryForObject("""
                INSERT INTO agent_tasks
                    (workspace_id, agent_id, agent_version_id, input, context, input_hash, status,
                     requested_by, timeout_seconds, max_tokens, max_cost, started_at)
                VALUES (?, ?, ?, '{"task":"x"}'::jsonb, '{}'::jsonb, ?, 'RUNNING', ?, 300, 1000, 0.5, now())
                RETURNING id
                """, UUID.class, ws, agentId, versionId, SHA, userId);
        UUID runId = insertRun(ws, taskId, versionId, promptId, "RUNNING", null);
        jdbc.update("UPDATE agent_tasks SET final_run_id = ? WHERE id = ?", runId, taskId);
        return new Seed(ws, userId, agentId, promptId, versionId, taskId);
    }

    private UUID insertRun(UUID ws, UUID taskId, UUID versionId, UUID promptId, String status, String finishedSql) {
        String sql = "INSERT INTO agent_runs (workspace_id, task_id, attempt, status, agent_version_id, prompt_version_id, "
                + "model, cost_currency, started_at, finished_at) VALUES (?, ?, ?, ?, ?, ?, 'gpt-test', 'USD', "
                + "now() - interval '200 days', " + (finishedSql == null ? "NULL" : finishedSql) + ") RETURNING id";
        Integer attempt = jdbc.queryForObject(
                "SELECT COALESCE(MAX(attempt), 0) + 1 FROM agent_runs WHERE task_id = ?", Integer.class, taskId);
        return jdbc.queryForObject(sql, UUID.class, ws, taskId, attempt == null ? 1 : attempt, status, versionId, promptId);
    }

    private UUID insertStep(UUID ws, UUID taskId, UUID runId, int stepIndex, String stepType, String finishedSql) {
        return jdbc.queryForObject("""
                INSERT INTO agent_run_steps (workspace_id, task_id, run_id, step_index, step_type, status,
                    tool_code, call_id, name, started_at, finished_at)
                VALUES (?, ?, ?, ?, ?, 'SUCCEEDED', NULL, NULL, 'step', %s, %s) RETURNING id
                """.formatted(finishedSql, finishedSql), UUID.class, ws, taskId, runId, stepIndex, stepType);
    }

    private void insertUsage(UUID ws, UUID taskId, UUID runId, String occurredSql, UUID stepId) {
        jdbc.update("INSERT INTO model_usage_records (workspace_id, task_id, run_id, step_id, provider, model, "
                + "prompt_tokens, completion_tokens, total_tokens, cost_amount, cost_currency, pricing_version, status, "
                + "occurred_at) VALUES (?, ?, ?, ?, 'mock', 'gpt-test', 1, 1, 2, 0, 'USD', 'UNPRICED', 'SUCCESS', "
                + occurredSql + ")", ws, taskId, runId, stepId);
    }

    private void insertOutbox(UUID ws, UUID taskId, String status, String timeSql, String dedupeKey) {
        jdbc.update("INSERT INTO agent_task_outbox (workspace_id, task_id, event_type, payload, dedupe_key, status, "
                + "available_at, created_at, updated_at) VALUES (?, ?, 'DISPATCH_RUN', '{}'::jsonb, ?, ?, "
                + timeSql + ", " + timeSql + ", " + timeSql + ")", ws, taskId, dedupeKey, status);
    }

    private void insertDecision(UUID ws, UUID user, UUID agent, UUID version, UUID taskId, UUID runId) {
        jdbc.update("""
                INSERT INTO ai_decisions (workspace_id, agent_id, agent_version_id, agent_task_id, agent_run_id,
                    origin, objective, input_snapshot, proposed_action, risk_level, operation_class,
                    approval_requirement, approval_status, execution_status, status, action_payload_digest,
                    policy_version, actor_user_id, dedupe_key, created_by)
                VALUES (?, ?, ?, ?, ?, 'AI', 'objective', '{}'::jsonb,
                        '{"action_type":"campaign.budget.update"}'::jsonb, 'CRITICAL', 'FINANCIAL_ACTION',
                        'REQUIRED', 'PENDING', 'NOT_STARTED', 'PROPOSED', ?, 'v1', ?, ?, ?)
                """, ws, agent, version, taskId, runId, SHA, user, SHA, user);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
