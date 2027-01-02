package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 4.8.5 run callback (HMAC machine interface, real PostgreSQL 16): result /
 * steps / usage persistence, terminal run+task transitions, idempotent repeat,
 * terminal conflict 409, result schema failure (SCHEMA_INVALID, result not
 * stored, usage/steps kept, HTTP 200), task-terminal-first conflict, steps
 * merge rules (callId skip, stepIndex sequential), proposals as steps only,
 * UNPRICED usage cost and preserved gateway counters.
 */
@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.ai.internal.enabled=true",
        "affiliateos.ai.internal.hmac-secret=" + AiCallbackPostgresIntegrationTests.SECRET,
        "affiliateos.ai.internal.allowed-service-ids=affiliateos-python"
})
@AutoConfigureMockMvc
@Testcontainers
class AiCallbackPostgresIntegrationTests {

    static final String SECRET = "test-internal-secret-0123456789";
    private static final String SERVICE_ID = "affiliateos-python";
    private static final String SHA = "0123456789abcdef".repeat(4);
    private static final String STRICT_SCHEMA =
            "{\"type\":\"object\",\"additionalProperties\":false,\"properties\":{\"summary\":{\"type\":\"string\"}},\"required\":[\"summary\"]}";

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
        TestJwtKeys keys = TestJwtKeysHolder.INSTANCE;
        registry.add("affiliateos.security.jwt.private-key-path", () -> keys.privateKeyPath().toString());
        registry.add("affiliateos.security.jwt.public-key-path", () -> keys.publicKeyPath().toString());
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private WorkspaceRepository workspaceRepository;
    @Autowired
    private UserAccountRepository userAccountRepository;
    @Autowired
    private WorkspaceMembershipRepository membershipRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void succeededCallbackRecordsResultUsageStepsAndCompletesTask() throws Exception {
        Seed seed = seed();
        jdbc.update("UPDATE agent_runs SET tool_call_count = 2, approval_count = 1 WHERE id = ?", seed.runId());
        String body = callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null,
                "[{\"provider\":\"mock\",\"model\":\"gpt-test\",\"promptTokens\":10,\"completionTokens\":5,"
                        + "\"totalTokens\":15,\"latencyMs\":20,\"status\":\"SUCCESS\"},"
                        + "{\"provider\":\"mock\",\"model\":\"gpt-test\",\"promptTokens\":3,\"completionTokens\":2,"
                        + "\"totalTokens\":5}]",
                "[{\"stepIndex\":1,\"stepType\":\"MODEL_CALL\",\"status\":\"SUCCEEDED\",\"name\":\"gpt-test\","
                        + "\"durationMs\":120}]",
                "[]");

        MvcResult result = call(seed.runId(), body).andExpect(status().isOk()).andReturn();
        Map<String, Object> response = parse(result);
        assertEquals("SUCCEEDED", response.get("status"));
        assertEquals("SUCCEEDED", response.get("taskStatus"));
        assertEquals(Boolean.FALSE, response.get("duplicate"));
        assertEquals(Boolean.TRUE, response.get("schemaValid"));

        Map<String, Object> run = jdbc.queryForMap(
                "SELECT status, result::text AS result, tokens_input, tokens_output, tokens_total, cost_amount, "
                        + "cost_currency, tool_call_count, approval_count FROM agent_runs WHERE id = ?", seed.runId());
        assertEquals("SUCCEEDED", run.get("status"));
        assertTrue(String.valueOf(run.get("result")).contains("summary"));
        assertEquals(13, ((Number) run.get("tokens_input")).intValue());
        assertEquals(7, ((Number) run.get("tokens_output")).intValue());
        assertEquals(20, ((Number) run.get("tokens_total")).intValue());
        assertEquals(0, new java.math.BigDecimal(String.valueOf(run.get("cost_amount"))).signum());
        assertEquals("USD", run.get("cost_currency"));
        assertEquals(2, ((Number) run.get("tool_call_count")).intValue(), "gateway tool count is preserved");
        assertEquals(1, ((Number) run.get("approval_count")).intValue(), "gateway approval count is preserved");
        assertEquals("SUCCEEDED", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, seed.taskId()));

        // Usage ledger: 2 rows, cost 0, UNPRICED, USD; tokens as reported.
        assertEquals(2, count("SELECT COUNT(*) FROM model_usage_records WHERE run_id = ?", seed.runId()));
        assertEquals(2, count("SELECT COUNT(*) FROM model_usage_records WHERE run_id = ? AND pricing_version = 'UNPRICED' "
                + "AND cost_amount = 0 AND cost_currency = 'USD' AND status = 'SUCCESS'", seed.runId()));
        assertEquals(20, count("SELECT COALESCE(SUM(total_tokens), 0) FROM model_usage_records WHERE run_id = ?", seed.runId()));

        // Steps: one MODEL_CALL appended with sequential stepIndex and reported duration.
        Map<String, Object> step = jdbc.queryForMap(
                "SELECT step_index, step_type, status, name, duration_ms, detail::text AS detail "
                        + "FROM agent_run_steps WHERE run_id = ?", seed.runId());
        assertEquals(1, ((Number) step.get("step_index")).intValue());
        assertEquals("MODEL_CALL", step.get("step_type"));
        assertEquals("SUCCEEDED", step.get("status"));
        assertEquals(120, ((Number) step.get("duration_ms")).intValue());
        assertTrue(String.valueOf(step.get("detail")).contains("CALLBACK"));

        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_SUCCEEDED'", seed.workspaceId()));
        String metadata = jdbc.queryForObject(
                "SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_SUCCEEDED'",
                String.class, seed.workspaceId());
        assertTrue(metadata.contains("SYSTEM"));
        assertTrue(metadata.contains("\"tokensTotal\": 20") || metadata.contains("\"tokensTotal\":20"));

        // Duplicate callback: 200 idempotent, nothing appended twice.
        MvcResult repeat = call(seed.runId(), body).andExpect(status().isOk()).andReturn();
        assertEquals(Boolean.TRUE, parse(repeat).get("duplicate"));
        assertEquals(2, count("SELECT COUNT(*) FROM model_usage_records WHERE run_id = ?", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ?", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_SUCCEEDED'", seed.workspaceId()));
    }

    @Test
    void failedCancelledAndTimedOutCallbacksDriveTerminalStates() throws Exception {
        Seed failed = seed();
        call(failed.runId(), callbackBody("FAILED", null, "MODEL_PROVIDER_ERROR", "[]", "[]", "[]"))
                .andExpect(status().isOk());
        assertEquals("FAILED", jdbc.queryForObject("SELECT status FROM agent_runs WHERE id = ?", String.class, failed.runId()));
        assertEquals("MODEL_PROVIDER_ERROR", jdbc.queryForObject("SELECT error_code FROM agent_runs WHERE id = ?", String.class, failed.runId()));
        assertEquals("FAILED", jdbc.queryForObject("SELECT status FROM agent_tasks WHERE id = ?", String.class, failed.taskId()));
        assertEquals("MODEL_PROVIDER_ERROR", jdbc.queryForObject("SELECT failure_code FROM agent_tasks WHERE id = ?", String.class, failed.taskId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_FAILED'", failed.workspaceId()));

        Seed cancelled = seed();
        call(cancelled.runId(), callbackBody("CANCELLED", null, "CANCELLED", "[]", "[]", "[]"))
                .andExpect(status().isOk());
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM agent_runs WHERE id = ?", String.class, cancelled.runId()));
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM agent_tasks WHERE id = ?", String.class, cancelled.taskId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_CANCELLED'", cancelled.workspaceId()));

        Seed timedOut = seed();
        call(timedOut.runId(), callbackBody("TIMED_OUT", null, null, "[]", "[]", "[]"))
                .andExpect(status().isOk());
        assertEquals("TIMED_OUT", jdbc.queryForObject("SELECT status FROM agent_runs WHERE id = ?", String.class, timedOut.runId()));
        assertEquals("TIMEOUT", jdbc.queryForObject("SELECT error_code FROM agent_runs WHERE id = ?", String.class, timedOut.runId()));
        assertEquals("TIMED_OUT", jdbc.queryForObject("SELECT status FROM agent_tasks WHERE id = ?", String.class, timedOut.taskId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_TIMED_OUT'", timedOut.workspaceId()));
    }

    @Test
    void schemaInvalidResultFailsRunButKeepsUsageAndSteps() throws Exception {
        Seed seed = seed();
        String body = callbackBody("SUCCEEDED", "{\"other\":1}", null,
                "[{\"provider\":\"mock\",\"model\":\"gpt-test\",\"promptTokens\":10,\"completionTokens\":5,\"totalTokens\":15}]",
                "[{\"stepIndex\":1,\"stepType\":\"MODEL_CALL\",\"status\":\"SUCCEEDED\",\"name\":\"gpt-test\"}]",
                "[{\"actionType\":\"campaign.budget.update\",\"target\":{},\"params\":{},\"objective\":\"x\"}]");

        MvcResult result = call(seed.runId(), body).andExpect(status().isOk()).andReturn();
        Map<String, Object> response = parse(result);
        assertEquals("FAILED", response.get("status"));
        assertEquals("FAILED", response.get("taskStatus"));
        assertEquals("SCHEMA_INVALID", response.get("errorCode"));
        assertEquals(Boolean.FALSE, response.get("schemaValid"));
        // 4.8.7: a schema-invalid run never converts proposals into Decisions.
        assertEquals(0, ((Number) response.get("decisionsCreated")).intValue());
        assertEquals(0, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ?", seed.workspaceId()));

        Map<String, Object> run = jdbc.queryForMap(
                "SELECT status, error_code, result::text AS result, tokens_total FROM agent_runs WHERE id = ?", seed.runId());
        assertEquals("FAILED", run.get("status"));
        assertEquals("SCHEMA_INVALID", run.get("error_code"));
        assertEquals(null, run.get("result"), "invalid result is never stored");
        assertEquals(15, ((Number) run.get("tokens_total")).intValue());
        assertEquals("FAILED", jdbc.queryForObject("SELECT status FROM agent_tasks WHERE id = ?", String.class, seed.taskId()));
        assertEquals("SCHEMA_INVALID", jdbc.queryForObject("SELECT failure_code FROM agent_tasks WHERE id = ?", String.class, seed.taskId()));
        assertEquals(1, count("SELECT COUNT(*) FROM model_usage_records WHERE run_id = ?", seed.runId()));
        assertEquals(2, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ?", seed.runId()),
                "payload MODEL_CALL step + skipped PROPOSAL step");
        String proposalDetail = jdbc.queryForObject(
                "SELECT detail::text FROM agent_run_steps WHERE run_id = ? AND name = 'PROPOSAL'",
                String.class, seed.runId());
        assertTrue(proposalDetail.contains("SKIPPED"));
        assertTrue(proposalDetail.contains("SCHEMA_INVALID"));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_FAILED'", seed.workspaceId()));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AI_DECISION_CREATED'", seed.workspaceId()));

        // P2-1: replaying the same SUCCEEDED callback after the run became FAILED/SCHEMA_INVALID
        // is an idempotent duplicate (200), not a conflict; nothing is appended twice.
        MvcResult replay = call(seed.runId(), body).andExpect(status().isOk()).andReturn();
        Map<String, Object> replayBody = parse(replay);
        assertEquals(Boolean.TRUE, replayBody.get("duplicate"));
        assertEquals(Boolean.FALSE, replayBody.get("schemaValid"));
        assertEquals("SCHEMA_INVALID", replayBody.get("errorCode"));
        assertEquals(1, count("SELECT COUNT(*) FROM model_usage_records WHERE run_id = ?", seed.runId()));
        assertEquals(2, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ?", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_FAILED'", seed.workspaceId()));
        assertEquals(0, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ?", seed.workspaceId()));
    }

    @Test
    void overLimitAndInvalidShapesAreRejectedWithoutSideEffects() throws Exception {
        Seed seed = seed();
        String usageItem = "{\"provider\":\"mock\",\"model\":\"gpt-test\",\"promptTokens\":1,"
                + "\"completionTokens\":1,\"totalTokens\":2}";
        String stepItem = "{\"stepIndex\":1,\"stepType\":\"MODEL_CALL\",\"status\":\"SUCCEEDED\"}";
        String proposalItem = "{\"actionType\":\"campaign.budget.update\",\"target\":{},\"params\":{},\"objective\":\"x\"}";
        // Count limits -> 400 VALIDATION_FAILED.
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null,
                "[" + String.join(",", java.util.Collections.nCopies(201, usageItem)) + "]", "[]", "[]"))
                .andExpect(status().isBadRequest());
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]",
                "[" + String.join(",", java.util.Collections.nCopies(201, stepItem)) + "]", "[]"))
                .andExpect(status().isBadRequest());
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]", "[]",
                "[" + String.join(",", java.util.Collections.nCopies(51, proposalItem)) + "]"))
                .andExpect(status().isBadRequest());
        // Oversized result (> 256KB canonical) -> 400.
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"" + "a".repeat(270_000) + "\"}", null,
                "[]", "[]", "[]")).andExpect(status().isBadRequest());
        // Out-of-range / malformed fields -> 400.
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null,
                "[{\"provider\":\"mock\",\"model\":\"gpt-test\",\"promptTokens\":20000000,\"completionTokens\":0,"
                        + "\"totalTokens\":0}]", "[]", "[]")).andExpect(status().isBadRequest());
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]",
                "[{\"stepIndex\":0,\"stepType\":\"MODEL_CALL\",\"status\":\"SUCCEEDED\"}]", "[]"))
                .andExpect(status().isBadRequest());
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]",
                "[{\"stepIndex\":1,\"stepType\":\"TOOL_CALL\",\"status\":\"SUCCEEDED\","
                        + "\"toolCode\":\"analytics.get_overview\",\"callId\":\"bad call!\"}]", "[]"))
                .andExpect(status().isBadRequest());
        // Nothing was applied by any rejected callback.
        assertEquals("RUNNING", jdbc.queryForObject("SELECT status FROM agent_runs WHERE id = ?", String.class, seed.runId()));
        assertEquals(0, count("SELECT COUNT(*) FROM model_usage_records WHERE run_id = ?", seed.runId()));
        assertEquals(0, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ?", seed.runId()));
    }

    @Test
    void terminalTaskIsNotChangedAndConflictIsAudited() throws Exception {
        Seed seed = seed();
        jdbc.update("UPDATE agent_tasks SET status = 'CANCELLED', cancelled_by = ?, finished_at = now() WHERE id = ?",
                seed.userId(), seed.taskId());
        String body = callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null,
                "[{\"provider\":\"mock\",\"model\":\"gpt-test\",\"promptTokens\":4,\"completionTokens\":1,\"totalTokens\":5}]",
                "[]", "[]");

        MvcResult result = call(seed.runId(), body).andExpect(status().isOk()).andReturn();
        Map<String, Object> response = parse(result);
        assertEquals("SUCCEEDED", response.get("status"));
        assertEquals("CANCELLED", response.get("taskStatus"));
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM agent_tasks WHERE id = ?", String.class, seed.taskId()),
                "the terminal task is never overwritten by a late callback");
        assertEquals("SUCCEEDED", jdbc.queryForObject("SELECT status FROM agent_runs WHERE id = ?", String.class, seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM model_usage_records WHERE run_id = ?", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_CALLBACK_CONFLICT'", seed.workspaceId()));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_SUCCEEDED'", seed.workspaceId()));
    }

    @Test
    void differentTerminalStatusIsAConflict() throws Exception {
        Seed seed = seed();
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]", "[]", "[]"))
                .andExpect(status().isOk());
        MvcResult conflict = call(seed.runId(), callbackBody("FAILED", null, "MODEL_PROVIDER_ERROR", "[]", "[]", "[]"))
                .andExpect(status().isConflict()).andReturn();
        assertEquals("AGENT_RUN_STATE_CONFLICT", String.valueOf(parse(conflict).get("code")));
        assertEquals("SUCCEEDED", jdbc.queryForObject("SELECT status FROM agent_runs WHERE id = ?", String.class, seed.runId()));
    }

    @Test
    void stepsMergeRulesAndProposalsCreateDecisionRecords() throws Exception {
        Seed seed = seed();
        // Pre-existing gateway TOOL_CALL step for callId c1.
        jdbc.update("""
                INSERT INTO agent_run_steps
                    (workspace_id, task_id, run_id, step_index, step_type, status, tool_code, call_id, name,
                     started_at, finished_at)
                VALUES (?, ?, ?, 1, 'TOOL_CALL', 'SUCCEEDED', 'analytics.get_overview', 'c1', 'Get Analytics Overview',
                        now(), now())
                """, seed.workspaceId(), seed.taskId(), seed.runId());
        UUID campaignId = UUID.randomUUID();
        String body = callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]",
                "[{\"stepIndex\":1,\"stepType\":\"TOOL_CALL\",\"status\":\"SUCCEEDED\",\"toolCode\":\"analytics.get_overview\","
                        + "\"callId\":\"c1\"},"
                        + "{\"stepIndex\":2,\"stepType\":\"TOOL_CALL\",\"status\":\"SUCCEEDED\",\"toolCode\":\"analytics.get_overview\","
                        + "\"callId\":\"c2\"},"
                        + "{\"stepIndex\":3,\"stepType\":\"MODEL_CALL\",\"status\":\"SUCCEEDED\",\"name\":\"gpt-test\"}]",
                "[{\"actionType\":\"campaign.budget.update\",\"target\":{\"resourceType\":\"CAMPAIGN\","
                        + "\"resourceId\":\"" + campaignId + "\"},"
                        + "\"params\":{\"budget\":1},\"budgetImpact\":{\"amount\":1},\"objective\":\"Optimize budget\","
                        + "\"confidence\":0.9}]");

        MvcResult result = call(seed.runId(), body).andExpect(status().isOk()).andReturn();
        Map<String, Object> response = parse(result);
        assertEquals(1, ((Number) response.get("decisionsCreated")).intValue());
        assertEquals(0, ((Number) response.get("decisionsDuplicate")).intValue());
        assertEquals(0, ((Number) response.get("decisionsRejected")).intValue());

        assertEquals(4, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ?", seed.runId()),
                "existing c1 step is skipped; c2 + MODEL_CALL + PROPOSAL are appended");
        assertEquals(1, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ? AND call_id = 'c1'", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ? AND call_id = 'c2'", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ? AND step_type = 'VALIDATION' AND name = 'PROPOSAL'", seed.runId()));
        assertEquals(4, count("SELECT MAX(step_index) FROM agent_run_steps WHERE run_id = ?", seed.runId()));
        String detail = jdbc.queryForObject(
                "SELECT detail::text FROM agent_run_steps WHERE run_id = ? AND name = 'PROPOSAL'", String.class, seed.runId());
        assertTrue(detail.contains("campaign.budget.update"));
        assertTrue(detail.contains("CREATED"));
        assertTrue(!detail.contains("budget\":1") || detail.contains("hasBudgetImpact"));

        // 4.8.7: exactly one immutable Decision (server-classified from action_policies).
        assertEquals(1, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ?", seed.workspaceId()));
        Map<String, Object> decision = jdbc.queryForMap(
                "SELECT id, origin, status, operation_class, risk_level, approval_requirement, approval_status, "
                        + "execution_status, policy_version, action_payload_digest, dedupe_key, actor_user_id, "
                        + "created_by, agent_task_id, agent_run_id, agent_id, agent_version_id, "
                        + "proposed_action::text AS proposed_action, target_resource_type, target_resource_id, "
                        + "input_snapshot::text AS input_snapshot, objective FROM ai_decisions WHERE workspace_id = ?",
                seed.workspaceId());
        assertEquals("AI", decision.get("origin"));
        assertEquals("PROPOSED", decision.get("status"));
        assertEquals("FINANCIAL_ACTION", decision.get("operation_class"));
        assertEquals("CRITICAL", decision.get("risk_level"), "FINANCIAL_ACTION maps to CRITICAL risk");
        assertEquals("REQUIRED", decision.get("approval_requirement"));
        assertEquals("PENDING", decision.get("approval_status"), "Phase B records the requirement, no approval row");
        assertEquals("NOT_STARTED", decision.get("execution_status"));
        assertEquals("v1", decision.get("policy_version"));
        assertEquals(64, String.valueOf(decision.get("action_payload_digest")).length());
        assertEquals(64, String.valueOf(decision.get("dedupe_key")).length());
        assertEquals(seed.userId().toString(), decision.get("actor_user_id").toString());
        assertEquals(seed.taskId().toString(), decision.get("agent_task_id").toString());
        assertEquals(seed.runId().toString(), decision.get("agent_run_id").toString());
        assertEquals(seed.agentId().toString(), decision.get("agent_id").toString());
        assertEquals(seed.versionId().toString(), decision.get("agent_version_id").toString());
        assertTrue(String.valueOf(decision.get("proposed_action")).contains("campaign.budget.update"));
        assertTrue(String.valueOf(decision.get("proposed_action")).contains("campaign.update_budget"));
        assertEquals("CAMPAIGN", decision.get("target_resource_type"));
        assertEquals(campaignId.toString(), decision.get("target_resource_id").toString());
        assertTrue(String.valueOf(decision.get("input_snapshot")).contains("resultDigest"));
        assertEquals("Optimize budget", decision.get("objective"));
        assertTrue(detail.contains(decision.get("id").toString()));
        // Decision history + audit + run counter.
        assertEquals(1, count("SELECT COUNT(*) FROM ai_decision_events WHERE decision_id = ? AND event_type = 'CREATED'",
                UUID.fromString(decision.get("id").toString())));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AI_DECISION_CREATED'", seed.workspaceId()));
        // Audit metadata is redacted: no objective/model text and no raw action params.
        String createdMetadata = jdbc.queryForObject(
                "SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = 'AI_DECISION_CREATED'",
                String.class, seed.workspaceId());
        assertTrue(!createdMetadata.contains("Optimize budget"), "objective/model text must not be in audit metadata");
        assertTrue(!createdMetadata.contains("\"budget\""), "raw action params must not be in audit metadata");
        assertEquals(1, count("SELECT decision_count FROM agent_runs WHERE id = ?", seed.runId()));
        assertEquals(0, count("SELECT COUNT(*) FROM agent_approvals WHERE workspace_id = ?", seed.workspaceId()),
                "Phase B never creates approval rows");
        // Duplicate callback: idempotent, no second Decision/step/audit/event.
        MvcResult replay = call(seed.runId(), body).andExpect(status().isOk()).andReturn();
        assertEquals(Boolean.TRUE, parse(replay).get("duplicate"));
        assertEquals(1, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ?", seed.workspaceId()));
        assertEquals(1, count("SELECT COUNT(*) FROM ai_decision_events WHERE workspace_id = ?", seed.workspaceId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AI_DECISION_CREATED'", seed.workspaceId()));
        assertEquals(4, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ?", seed.runId()));
        assertEquals(1, count("SELECT decision_count FROM agent_runs WHERE id = ?", seed.runId()));
    }

    @Test
    void unregisteredProposalActionIsRejectedPerProposalWithoutDecision() throws Exception {
        Seed seed = seed();
        String body = callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]", "[]",
                "[{\"actionType\":\"campaign.budget.update\",\"target\":{},\"params\":{\"budget\":1},"
                        + "\"objective\":\"valid proposal\"},"
                        + "{\"actionType\":\"campaign.unknown.action\",\"target\":{},\"params\":{},"
                        + "\"objective\":\"hidden objective text\"}]");

        MvcResult result = call(seed.runId(), body).andExpect(status().isOk()).andReturn();
        Map<String, Object> response = parse(result);
        assertEquals("SUCCEEDED", response.get("status"));
        assertEquals(1, ((Number) response.get("decisionsCreated")).intValue());
        assertEquals(1, ((Number) response.get("decisionsRejected")).intValue());

        // Only the registered action becomes a Decision.
        assertEquals(1, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ?", seed.workspaceId()));
        assertEquals(1, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ? AND proposed_action->>'action_type' = 'campaign.budget.update'", seed.workspaceId()));
        assertEquals(0, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ? AND proposed_action->>'action_type' = 'campaign.unknown.action'", seed.workspaceId()));
        // The unregistered proposal is traced as a POLICY_REJECTED step and audited against the run.
        assertEquals(2, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ? AND name = 'PROPOSAL'", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ? AND name = 'PROPOSAL' AND detail->>'outcome' = 'POLICY_REJECTED'", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AI_DECISION_PROPOSAL_REJECTED'", seed.workspaceId()));
        String metadata = jdbc.queryForObject(
                "SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = 'AI_DECISION_PROPOSAL_REJECTED'",
                String.class, seed.workspaceId());
        assertTrue(metadata.contains("AI_DECISION_ACTION_NOT_ALLOWED"));
        assertTrue(metadata.contains("campaign.unknown.action"));
        assertTrue(!metadata.contains("hidden objective text"),
                "the proposal objective text is not copied into audit metadata");
        assertTrue(!metadata.contains("hidden"), "neither is any fragment of the objective text");
        assertEquals(1, count("SELECT decision_count FROM agent_runs WHERE id = ?", seed.runId()));
        // A policy-rejected proposal does not change the run/task terminal state (the run succeeded;
        // the proposal is simply not convertible into a Decision).
        assertEquals("SUCCEEDED", jdbc.queryForObject("SELECT status FROM agent_runs WHERE id = ?", String.class, seed.runId()));
        assertEquals("SUCCEEDED", jdbc.queryForObject("SELECT status FROM agent_tasks WHERE id = ?", String.class, seed.taskId()));
    }

    @Test
    void sameActionAtDifferentProposalIndicesCreatesDistinctDecisions() throws Exception {
        Seed seed = seed();
        String proposal = "{\"actionType\":\"campaign.budget.update\",\"target\":{},\"params\":{\"budget\":1},"
                + "\"objective\":\"same action twice\"}";
        String body = callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]", "[]",
                "[" + proposal + "," + proposal + "]");

        MvcResult result = call(seed.runId(), body).andExpect(status().isOk()).andReturn();
        Map<String, Object> response = parse(result);
        assertEquals(2, ((Number) response.get("decisionsCreated")).intValue(),
                "dedupe_key includes the proposal index: two proposals are two Decisions (1:1)");
        assertEquals(0, ((Number) response.get("decisionsDuplicate")).intValue());
        assertEquals(2, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ?", seed.workspaceId()));
        assertEquals(2, count("SELECT COUNT(DISTINCT dedupe_key) FROM ai_decisions WHERE workspace_id = ?", seed.workspaceId()));
        assertEquals(2, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AI_DECISION_CREATED'", seed.workspaceId()));
        assertEquals(2, count("SELECT decision_count FROM agent_runs WHERE id = ?", seed.runId()));
    }

    @Test
    void invalidCallbacksAreRejectedAndBadSignatureIs401() throws Exception {
        Seed seed = seed();
        // Unknown status.
        call(seed.runId(), callbackBody("DONE", null, null, "[]", "[]", "[]")).andExpect(status().isBadRequest());
        // FAILED without errorCode.
        call(seed.runId(), callbackBody("FAILED", null, null, "[]", "[]", "[]")).andExpect(status().isBadRequest());
        // STARTED step is not a callback terminal state.
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]",
                "[{\"stepIndex\":1,\"stepType\":\"MODEL_CALL\",\"status\":\"STARTED\"}]", "[]"))
                .andExpect(status().isBadRequest());
        // Negative tokens.
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null,
                "[{\"provider\":\"mock\",\"model\":\"gpt-test\",\"promptTokens\":-1,\"completionTokens\":0,\"totalTokens\":0}]",
                "[]", "[]")).andExpect(status().isBadRequest());
        // Invalid proposal action type.
        call(seed.runId(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]", "[]",
                "[{\"actionType\":\"Bad Action!\",\"target\":{},\"params\":{},\"objective\":\"x\"}]"))
                .andExpect(status().isBadRequest());
        // Nothing was applied by the rejected callbacks.
        assertEquals("RUNNING", jdbc.queryForObject("SELECT status FROM agent_runs WHERE id = ?", String.class, seed.runId()));
        // Unknown run.
        call(UUID.randomUUID(), callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]", "[]", "[]"))
                .andExpect(status().isNotFound());
        // Bad signature -> 401 from the HMAC filter.
        MockHttpServletRequestBuilder unsigned = post("/internal/v1/agent-runs/" + seed.runId() + "/callback")
                .contentType(MediaType.APPLICATION_JSON)
                .content(callbackBody("SUCCEEDED", "{\"summary\":\"ok\"}", null, "[]", "[]", "[]"));
        mockMvc.perform(unsigned).andExpect(status().isUnauthorized());
    }

    // --------------------------------------------------------------- helpers

    private record Seed(UUID workspaceId, UUID userId, UUID agentId, UUID versionId, UUID taskId, UUID runId) {
    }

    private Seed seed() {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace("AI Callback WS", "cb-" + UUID.randomUUID()));
        UserAccount user = createActiveUser("cb");
        Role role = roleRepository.findByCode("OWNER").orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        membershipRepository.saveAndFlush(membership);
        UUID wsId = workspace.getId();
        UUID userId = user.getId();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        UUID agentId = jdbc.queryForObject(
                "INSERT INTO agents (workspace_id, code, name, created_by) VALUES (?, ?, 'Callback Agent', ?) RETURNING id",
                UUID.class, wsId, "agent_" + suffix, userId);
        UUID promptId = jdbc.queryForObject("""
                INSERT INTO prompt_versions
                    (workspace_id, code, version, name, content, variables, content_hash, status, created_by, published_at)
                VALUES (?, ?, 1, 'Prompt', 'Do {{task}}',
                        '[{"name":"task","required":true,"type":"string"}]'::jsonb, ?, 'PUBLISHED', ?, now())
                RETURNING id
                """, UUID.class, wsId, "prompt_" + suffix, SHA, userId);
        UUID versionId = jdbc.queryForObject("""
                INSERT INTO agent_versions
                    (workspace_id, agent_id, version, status, prompt_version_id, model, model_params,
                     input_schema, output_schema, timeout_seconds, max_tokens, max_cost, created_by, published_at)
                VALUES (?, ?, 1, 'PUBLISHED', ?, 'gpt-test', '{}'::jsonb, '{"type":"object"}'::jsonb,
                        ?::jsonb, 300, 1000, 0.5, ?, now())
                RETURNING id
                """, UUID.class, wsId, agentId, promptId, STRICT_SCHEMA, userId);
        jdbc.update("""
                INSERT INTO agent_version_tools (agent_version_id, tool_id, workspace_id)
                SELECT ?, id, ? FROM agent_tools WHERE code = 'analytics.get_overview'
                """, versionId, wsId);
        UUID taskId = jdbc.queryForObject("""
                INSERT INTO agent_tasks
                    (workspace_id, agent_id, agent_version_id, input, context, input_hash, status,
                     requested_by, timeout_seconds, max_tokens, max_cost, started_at)
                VALUES (?, ?, ?, '{"task":"x"}'::jsonb, '{}'::jsonb, ?, 'RUNNING', ?, 300, 1000, 0.5, now())
                RETURNING id
                """, UUID.class, wsId, agentId, versionId, SHA, userId);
        UUID runId = jdbc.queryForObject("""
                INSERT INTO agent_runs
                    (workspace_id, task_id, attempt, status, agent_version_id, prompt_version_id, model,
                     cost_currency, started_at)
                VALUES (?, ?, 1, 'RUNNING', ?, ?, 'gpt-test', 'USD', now())
                RETURNING id
                """, UUID.class, wsId, taskId, versionId, promptId);
        jdbc.update("UPDATE agent_tasks SET final_run_id = ? WHERE id = ?", runId, taskId);
        return new Seed(wsId, userId, agentId, versionId, taskId, runId);
    }

    private String callbackBody(
            String status, String resultJson, String errorCode, String usageJson, String stepsJson,
            String proposalsJson) {
        StringBuilder builder = new StringBuilder();
        builder.append("{\"status\":\"").append(status).append('"');
        if (resultJson != null) {
            builder.append(",\"result\":").append(resultJson);
        }
        if (errorCode != null) {
            builder.append(",\"errorCode\":\"").append(errorCode).append('"');
        }
        builder.append(",\"usage\":").append(usageJson);
        builder.append(",\"steps\":").append(stepsJson);
        builder.append(",\"proposals\":").append(proposalsJson);
        builder.append('}');
        return builder.toString();
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(prefix + "-" + UUID.randomUUID() + "@example.test",
                "Callback " + prefix, passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private org.springframework.test.web.servlet.ResultActions call(UUID runId, String body) throws Exception {
        String path = "/internal/v1/agent-runs/" + runId + "/callback";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        long timestamp = Instant.now().getEpochSecond();
        String nonce = (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "");
        String signature = HttpAgentRuntimeClient.sign(
                SECRET, SERVICE_ID, Long.toString(timestamp), nonce, "POST", path, bytes);
        MockHttpServletRequestBuilder builder = post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(bytes)
                .header("X-AO-Service-Id", SERVICE_ID)
                .header("X-AO-Timestamp", Long.toString(timestamp))
                .header("X-AO-Nonce", nonce)
                .header("X-AO-Signature", signature);
        return mockMvc.perform(builder);
    }

    private Map<String, Object> parse(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$");
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    @AfterAll
    static void deleteTemporaryJwtKeys() throws IOException {
        TestJwtKeysHolder.INSTANCE.delete();
    }

    private record TestJwtKeys(Path privateKeyPath, Path publicKeyPath) {
        private static TestJwtKeys create() {
            try {
                KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
                generator.initialize(2048);
                KeyPair keyPair = generator.generateKeyPair();
                Path directory = Files.createTempDirectory("affiliateos-ai-callback-jwt-");
                Path privatePath = directory.resolve("jwt-private.pem");
                Path publicPath = directory.resolve("jwt-public.pem");
                writePem(privatePath, "PRIVATE KEY", ((RSAPrivateKey) keyPair.getPrivate()).getEncoded());
                writePem(publicPath, "PUBLIC KEY", ((RSAPublicKey) keyPair.getPublic()).getEncoded());
                return new TestJwtKeys(privatePath, publicPath);
            } catch (GeneralSecurityException | IOException exception) {
                throw new IllegalStateException("Unable to prepare integration-test JWT keys.", exception);
            }
        }

        private static void writePem(Path path, String type, byte[] encodedKey) throws IOException {
            String pem = "-----BEGIN " + type + "-----\n"
                    + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encodedKey)
                    + "\n-----END " + type + "-----\n";
            Files.writeString(path, pem);
        }

        private void delete() throws IOException {
            Files.deleteIfExists(privateKeyPath);
            Files.deleteIfExists(publicKeyPath);
            Path directory = privateKeyPath.getParent();
            if (directory != null) {
                Files.deleteIfExists(directory);
            }
        }
    }

    private static final class TestJwtKeysHolder {
        private static final TestJwtKeys INSTANCE = TestJwtKeys.create();
    }
}
