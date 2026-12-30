package com.affiliateos.backend.ai.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * V43-V46 (4.8 data layer): tables, tenant composite FKs, idempotency
 * constraints, permission/tool/policy seeds. Runs against a real PostgreSQL 16
 * container through Flyway, like the other module migration tests.
 */
@Testcontainers
class AiMigrationPostgresIntegrationTests {

    private static final String SHA = "0123456789abcdef".repeat(4);
    private static final String DEDUPE_1 = "1".repeat(64);
    private static final String DEDUPE_2 = "2".repeat(64);
    private static final String DEDUPE_3 = "3".repeat(64);
    private static final String OUTBOX_DEDUPE = "4".repeat(64);

    private static final List<String> AI_TABLES = List.of(
            "agents", "agent_versions", "agent_tools", "agent_version_tools", "prompt_versions",
            "agent_tasks", "agent_runs", "agent_run_steps", "agent_task_outbox",
            "agent_approvals", "model_usage_records", "model_pricing",
            "ai_decisions", "ai_decision_events", "ai_decision_evaluations", "action_policies");

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_migration")
                    .withUsername("affiliateos_migration")
                    .withPassword("affiliateos_migration")
                    .withInitScript("db/init/create-affiliateos-app-role.sql");

    private static JdbcTemplate migrateAndJdbc() {
        String url = POSTGRES.getJdbcUrl();
        String user = POSTGRES.getUsername();
        String password = POSTGRES.getPassword();
        Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        return new JdbcTemplate(new DriverManagerDataSource(url, user, password));
    }

    @Test
    void v43ToV46CreateTablesConstraintsAndSeeds() {
        JdbcTemplate jdbc = migrateAndJdbc();

        for (String table : AI_TABLES) {
            assertEquals(1, count(jdbc,
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = '" + table + "'"),
                    "missing table " + table);
        }

        // Permissions (X-03): four ai:* codes; OWNER/ADMIN all four, MEMBER read+run.
        assertEquals(4, count(jdbc, "SELECT COUNT(*) FROM permissions WHERE code IN ('ai:read', 'ai:manage', 'ai:run', 'ai:approve')"));
        assertEquals(4, count(jdbc, "SELECT COUNT(*) FROM role_permissions rp JOIN roles r ON r.id = rp.role_id "
                + "JOIN permissions p ON p.id = rp.permission_id WHERE r.code = 'OWNER' AND p.code LIKE 'ai:%'"));
        assertEquals(4, count(jdbc, "SELECT COUNT(*) FROM role_permissions rp JOIN roles r ON r.id = rp.role_id "
                + "JOIN permissions p ON p.id = rp.permission_id WHERE r.code = 'ADMIN' AND p.code LIKE 'ai:%'"));
        assertEquals(2, count(jdbc, "SELECT COUNT(*) FROM role_permissions rp JOIN roles r ON r.id = rp.role_id "
                + "JOIN permissions p ON p.id = rp.permission_id WHERE r.code = 'MEMBER' AND p.code LIKE 'ai:%'"));
        assertEquals(1, count(jdbc, "SELECT COUNT(*) FROM role_permissions rp JOIN roles r ON r.id = rp.role_id "
                + "JOIN permissions p ON p.id = rp.permission_id WHERE r.code = 'MEMBER' AND p.code = 'ai:run'"));

        // Tool registry seed (X-05): nine tools; HIGH+WRITE always requires approval.
        assertEquals(9, count(jdbc, "SELECT COUNT(*) FROM agent_tools"));
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM agent_tools WHERE side_effect = 'WRITE' "
                + "AND risk_level = 'HIGH' AND requires_approval = false"));
        assertEquals(1, count(jdbc, "SELECT COUNT(*) FROM agent_tools WHERE code = 'content.create_draft_version' "
                + "AND risk_level = 'MEDIUM' AND side_effect = 'WRITE' AND requires_approval = false"));
        assertEquals(2, count(jdbc, "SELECT COUNT(*) FROM agent_tools WHERE code IN ('campaign.update_budget', 'campaign.update_status') "
                + "AND risk_level = 'HIGH' AND side_effect = 'WRITE' AND requires_approval = true"));

        // Action policies (P0-05 §2.2): conservative v1 seeds; FINANCIAL always requires approval + is financial.
        assertEquals(24, count(jdbc, "SELECT COUNT(*) FROM action_policies"));
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM action_policies WHERE operation_class = 'FINANCIAL_ACTION' "
                + "AND (requires_approval = false OR financial = false)"));
        assertEquals(1, count(jdbc, "SELECT COUNT(*) FROM action_policies WHERE action_type = 'content.create_draft_version' "
                + "AND operation_class = 'PREPARE' AND requires_approval = false"));
        assertEquals(1, count(jdbc, "SELECT COUNT(*) FROM action_policies WHERE action_type = 'campaign.budget.update' "
                + "AND operation_class = 'FINANCIAL_ACTION' AND requires_approval = true AND budget_implied = true "
                + "AND tool_code = 'campaign.update_budget'"));
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM action_policies WHERE action_type LIKE 'campaign.%' "
                + "AND operation_class = 'HIGH_RISK_WRITE' AND requires_approval = false"));
        // Pricing seeds are deferred until Q4/Q14: the table exists but stays empty.
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM model_pricing"));

        // No system prompt seed yet (needs a system user; design checklist G14).
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM prompt_versions"));
    }

    @Test
    void v43ToV46EnforceTenantIsolationIdempotencyAndDecisionConstraints() {
        JdbcTemplate jdbc = migrateAndJdbc();

        UUID workspaceA = insertWorkspace(jdbc);
        UUID workspaceB = insertWorkspace(jdbc);
        UUID userA = insertUser(jdbc);
        UUID userB = insertUser(jdbc);

        UUID agentA = insertAgent(jdbc, workspaceA, userA);
        UUID promptA = insertPrompt(jdbc, workspaceA, userA, "content_writer");
        UUID promptB = insertPrompt(jdbc, workspaceB, userB, "content_writer");

        // Same code/version is allowed in another workspace (tenant-scoped unique).
        UUID promptA2 = insertPrompt(jdbc, workspaceA, userA, "other_prompt");
        UUID versionA = insertAgentVersion(jdbc, workspaceA, agentA, promptA, userA, 1);

        // --- tenant composite FK: a task in workspace B cannot reference workspace A's agent
        DataAccessException crossTenant = assertThrows(DataAccessException.class, () -> insertTask(
                jdbc, workspaceB, agentA, versionA, userB, "cross-tenant"));
        assertNotNull(crossTenant.getMessage());

        // --- task idempotency: (workspace_id, idempotency_key) unique; NULL keys are not constrained
        insertTask(jdbc, workspaceA, agentA, versionA, userA, "idem-key-1");
        assertThrows(DataAccessException.class, () -> insertTask(jdbc, workspaceA, agentA, versionA, userA, "idem-key-1"));
        insertTask(jdbc, workspaceA, agentA, versionA, userA, null);
        insertTask(jdbc, workspaceA, agentA, versionA, userA, null);

        // --- prompt_versions: system built-ins (workspace_id NULL) are unique NULLS NOT DISTINCT
        insertSystemPrompt(jdbc, userA, "sys_prompt");
        assertThrows(DataAccessException.class, () -> insertSystemPrompt(jdbc, userA, "sys_prompt"));
        // Same code/version in a workspace coexists with the global prompt.
        insertPrompt(jdbc, workspaceA, userA, "sys_prompt");

        // --- Decision: dedupe_key unique per workspace; AI origin requires provenance
        insertDecision(jdbc, workspaceA, userA, DEDUPE_1, "HUMAN", null, null, null, null);
        assertThrows(DataAccessException.class, () -> insertDecision(
                jdbc, workspaceA, userA, DEDUPE_1, "HUMAN", null, null, null, null));
        assertThrows(DataAccessException.class, () -> insertDecision(
                jdbc, workspaceA, userA, DEDUPE_2, "AI", null, null, null, null));

        // --- approvals: decision_id or action_request_id required; one PENDING approval per decision
        UUID decisionId = insertDecision(jdbc, workspaceA, userA, DEDUPE_3, "HUMAN", null, null, null, null);
        insertApproval(jdbc, workspaceA, userA, decisionId, null);
        assertThrows(DataAccessException.class, () -> insertApproval(jdbc, workspaceA, userA, decisionId, null));
        assertThrows(DataAccessException.class, () -> insertApproval(jdbc, workspaceA, userA, null, null));

        // --- usage ledger + run attempt uniqueness
        UUID taskId = insertTask(jdbc, workspaceA, agentA, versionA, userA, "idem-run");
        UUID runId = insertRun(jdbc, workspaceA, taskId, versionA, promptA, 1);
        assertThrows(DataAccessException.class, () -> insertRun(jdbc, workspaceA, taskId, versionA, promptA, 1));
        insertUsage(jdbc, workspaceA, taskId, runId);
        assertThrows(DataAccessException.class, () -> insertUsage(jdbc, workspaceB, taskId, runId));

        // --- outbox dedupe uniqueness per workspace
        insertOutbox(jdbc, workspaceA, taskId, OUTBOX_DEDUPE);
        assertThrows(DataAccessException.class, () -> insertOutbox(jdbc, workspaceA, taskId, OUTBOX_DEDUPE));

        // sanity: unrelated prompt ids were created
        assertEquals(2, List.of(promptA2, promptB).size());
    }

    // ------------------------------------------------------------------ fixtures

    private static UUID insertWorkspace(JdbcTemplate jdbc) {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        return jdbc.queryForObject(
                "INSERT INTO workspaces (id, name, slug) VALUES (?, ?, ?) RETURNING id",
                UUID.class, UUID.randomUUID(), "AI Workspace", "ws" + suffix);
    }

    private static UUID insertUser(JdbcTemplate jdbc) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, display_name, password_hash, email_verified_at) "
                        + "VALUES (?, ?, ?, 'hash', now())",
                id, "ai-test-" + id + "@example.com", "AI Test User");
        return id;
    }

    private static UUID insertAgent(JdbcTemplate jdbc, UUID workspaceId, UUID userId) {
        return jdbc.queryForObject(
                "INSERT INTO agents (workspace_id, code, name, created_by) VALUES (?, 'content_writer', 'Agent', ?) RETURNING id",
                UUID.class, workspaceId, userId);
    }

    private static UUID insertPrompt(JdbcTemplate jdbc, UUID workspaceId, UUID userId, String code) {
        return jdbc.queryForObject(
                "INSERT INTO prompt_versions (workspace_id, code, version, content, content_hash, created_by) "
                        + "VALUES (?, ?, 1, 'Hello', ?, ?) RETURNING id",
                UUID.class, workspaceId, code, SHA, userId);
    }

    private static void insertSystemPrompt(JdbcTemplate jdbc, UUID userId, String code) {
        jdbc.update("INSERT INTO prompt_versions (workspace_id, code, version, content, content_hash, created_by) "
                + "VALUES (NULL, ?, 1, 'Hello', ?, ?)", code, SHA, userId);
    }

    private static UUID insertAgentVersion(
            JdbcTemplate jdbc, UUID workspaceId, UUID agentId, UUID promptId, UUID userId, int version) {
        return jdbc.queryForObject(
                "INSERT INTO agent_versions (workspace_id, agent_id, version, prompt_version_id, model, output_schema, created_by) "
                        + "VALUES (?, ?, ?, ?, 'gpt-test', '{\"type\":\"object\"}'::jsonb, ?) RETURNING id",
                UUID.class, workspaceId, agentId, version, promptId, userId);
    }

    private static UUID insertTask(
            JdbcTemplate jdbc, UUID workspaceId, UUID agentId, UUID versionId, UUID userId, String idempotencyKey) {
        return jdbc.queryForObject(
                "INSERT INTO agent_tasks (workspace_id, agent_id, agent_version_id, input_hash, requested_by, idempotency_key) "
                        + "VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
                UUID.class, workspaceId, agentId, versionId, SHA, userId, idempotencyKey);
    }

    private static UUID insertDecision(
            JdbcTemplate jdbc, UUID workspaceId, UUID userId, String dedupeKey, String origin,
            UUID agentId, UUID agentVersionId, UUID agentTaskId, UUID agentRunId) {
        return jdbc.queryForObject("""
                INSERT INTO ai_decisions
                    (workspace_id, agent_id, agent_version_id, agent_task_id, agent_run_id, origin, objective,
                     input_snapshot, proposed_action, risk_level, operation_class, approval_requirement,
                     action_payload_digest, policy_version, actor_user_id, dedupe_key, created_by, status)
                VALUES (?, ?, ?, ?, ?, ?, 'Objective', '{}'::jsonb, '{}'::jsonb, 'LOW', 'READ', 'NONE',
                        ?, 'v1', ?, ?, ?, 'PROPOSED')
                RETURNING id
                """, UUID.class, workspaceId, agentId, agentVersionId, agentTaskId, agentRunId, origin,
                SHA, userId, dedupeKey, userId);
    }

    private static void insertApproval(JdbcTemplate jdbc, UUID workspaceId, UUID actor, UUID decisionId, String actionRequestId) {
        jdbc.update("""
                INSERT INTO agent_approvals
                    (workspace_id, decision_id, action_request_id, action_type, operation_class, actor_user_id,
                     target_resource_type, payload, payload_digest, payload_schema_version, policy_version,
                     risk_level, expires_at)
                VALUES (?, ?, ?, 'campaign.budget.update', 'FINANCIAL_ACTION', ?, 'CAMPAIGN', '{}'::jsonb, ?
                        , 'v1', 'v1', 'HIGH', now() + interval '1 day')
                """, workspaceId, decisionId, actionRequestId, actor, SHA);
    }

    private static UUID insertRun(
            JdbcTemplate jdbc, UUID workspaceId, UUID taskId, UUID versionId, UUID promptId, int attempt) {
        return jdbc.queryForObject("""
                INSERT INTO agent_runs
                    (workspace_id, task_id, attempt, agent_version_id, prompt_version_id, model, cost_currency, started_at)
                VALUES (?, ?, ?, ?, ?, 'gpt-test', 'USD', now())
                RETURNING id
                """, UUID.class, workspaceId, taskId, attempt, versionId, promptId);
    }

    private static void insertUsage(JdbcTemplate jdbc, UUID workspaceId, UUID taskId, UUID runId) {
        jdbc.update("""
                INSERT INTO model_usage_records
                    (workspace_id, task_id, run_id, provider, model, prompt_tokens, completion_tokens, total_tokens,
                     cost_amount, cost_currency, pricing_version, status, occurred_at)
                VALUES (?, ?, ?, 'mock', 'gpt-test', 10, 5, 15, 0.000000, 'USD', 'v1', 'SUCCESS', now())
                """, workspaceId, taskId, runId);
    }

    private static void insertOutbox(JdbcTemplate jdbc, UUID workspaceId, UUID taskId, String dedupeKey) {
        jdbc.update("""
                INSERT INTO agent_task_outbox (workspace_id, task_id, event_type, dedupe_key)
                VALUES (?, ?, 'DISPATCH_RUN', ?)
                """, workspaceId, taskId, dedupeKey);
    }

    private static int count(JdbcTemplate jdbc, String sql) {
        Integer value = jdbc.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }
}
