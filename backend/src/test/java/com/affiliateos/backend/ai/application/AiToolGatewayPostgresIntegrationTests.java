package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentApprovalNotAvailableException;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 4.8.4 tool gateway + internal HMAC machine interface (real PostgreSQL 16,
 * MockMvc without JWT). Covers: HMAC signature/timestamp/replay guard, the five
 * gateway gates (whitelist, run-safe class, requested_by permission, argument
 * schema, active run/task), callId idempotency and conflict handling, the
 * run tool-call approval flow (request -> approve/reject -> single consume),
 * approval expiry/cancel, runtime-spec, audit metadata and no-store responses.
 */
@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.ai.internal.enabled=true",
        "affiliateos.ai.internal.hmac-secret=" + AiToolGatewayPostgresIntegrationTests.SECRET,
        "affiliateos.ai.internal.allowed-service-ids=affiliateos-python"
})
@AutoConfigureMockMvc
@Testcontainers
class AiToolGatewayPostgresIntegrationTests {

    static final String SECRET = "test-internal-secret-0123456789";
    private static final String SERVICE_ID = "affiliateos-python";
    private static final String SHA = "0123456789abcdef".repeat(4);
    private static final String APPROVAL_TOOL = "test.approval_tool";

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
    @Autowired
    private AgentApprovalService approvalService;
    @Autowired
    private AgentTaskService taskService;

    @TestConfiguration
    static class TestHandlers {
        @Bean
        ToolHandler testApprovalToolHandler() {
            return new ToolHandler() {
                @Override
                public String handlerKey() {
                    return APPROVAL_TOOL;
                }

                @Override
                public Map<String, Object> execute(ToolCallContext context, Map<String, Object> arguments) {
                    return Map.of("executed", true, "callId", context.callId());
                }
            };
        }
    }

    // ------------------------------------------------------------ HMAC guard

    @Test
    void hmacGuardRejectsMissingBadStaleAndReplayedRequests() throws Exception {
        Seed seed = seed("OWNER", false);
        String path = "/internal/v1/agents/" + seed.versionId() + "/runtime-spec";

        // Valid request passes and is no-store.
        MvcResult ok = call("GET", path, null).andExpect(status().isOk()).andReturn();
        assertEquals("no-store", ok.getResponse().getHeader("Cache-Control"));
        assertTrue(body(ok).contains("analytics.get_overview"));

        // Missing headers.
        mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        // Wrong signature (signed with another secret).
        long ts = Instant.now().getEpochSecond();
        String nonce = nonce();
        call("GET", path, null, SERVICE_ID, ts, nonce, "", "another-secret-value-0123456789")
                .andExpect(status().isUnauthorized());
        // Stale timestamp (window is 300s).
        call("GET", path, null, SERVICE_ID, ts - 3600, nonce(), "", SECRET)
                .andExpect(status().isUnauthorized());
        // Unknown service identity.
        call("GET", path, null, "unknown-service", ts, nonce(), "", SECRET)
                .andExpect(status().isUnauthorized());
        // Replay: same nonce is rejected the second time.
        String replayNonce = nonce();
        call("GET", path, null, SERVICE_ID, ts, replayNonce, "", SECRET).andExpect(status().isOk());
        call("GET", path, null, SERVICE_ID, ts, replayNonce, "", SECRET).andExpect(status().isUnauthorized());
        // Body tampering: signature over different bytes.
        Seed seed2 = seed("OWNER", false);
        String callPath = "/internal/v1/agent-runs/" + seed2.runId() + "/tool-calls";
        String goodBody = "{\"callId\":\"tamper-1\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}";
        String otherBody = "{\"callId\":\"tamper-1\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{\"currency\":\"USD\"}}";
        call("POST", callPath, goodBody, SERVICE_ID, Instant.now().getEpochSecond(), nonce(), otherBody, SECRET)
                .andExpect(status().isUnauthorized());
    }

    // --------------------------------------------------------- gateway gates

    @Test
    void analyticsOverviewExecutesAsRequesterAndIsIdempotentByCallId() throws Exception {
        Seed seed = seed("OWNER", false);
        String path = "/internal/v1/agent-runs/" + seed.runId() + "/tool-calls";
        String body = "{\"callId\":\"ov-1\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}";

        MvcResult first = call("POST", path, body).andExpect(status().isOk()).andReturn();
        Map<String, Object> response = parse(first);
        assertEquals("SUCCEEDED", response.get("status"));
        assertEquals("analytics.get_overview", response.get("toolCode"));
        assertNotNull(response.get("result"));
        assertEquals("no-store", first.getResponse().getHeader("Cache-Control"));
        Map<String, Object> step = jdbc.queryForMap(
                "SELECT status, tool_code, call_id, input_digest, output_digest FROM agent_run_steps WHERE run_id = ?", seed.runId());
        assertEquals("SUCCEEDED", step.get("status"));
        assertEquals("analytics.get_overview", step.get("tool_code"));
        assertEquals(1, count("SELECT tool_call_count FROM agent_runs WHERE id = ?", seed.runId()));
        // READ tools are traced in steps, never audited per call (only write tools write AGENT_TOOL_CALLED).
        assertEquals(0, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TOOL_CALLED'", seed.workspaceId()));

        // Same callId + same payload: replay returns the stored result, no second step/execution.
        MvcResult replay = call("POST", path, body).andExpect(status().isOk()).andReturn();
        assertEquals("SUCCEEDED", parse(replay).get("status"));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ?", seed.runId()));
        assertEquals(1, count("SELECT tool_call_count FROM agent_runs WHERE id = ?", seed.runId()));

        // GET tool-call returns status + stored result; unknown callId is 404.
        MvcResult poll = call("GET", path + "/ov-1", null).andExpect(status().isOk()).andReturn();
        assertEquals("SUCCEEDED", parse(poll).get("status"));
        assertNotNull(parse(poll).get("result"));
        call("GET", path + "/missing-call", null).andExpect(status().isNotFound());

        // Arguments: dates + currency accepted by the real analytics handler.
        call("POST", path, "{\"callId\":\"ov-2\",\"toolCode\":\"analytics.get_overview\","
                + "\"arguments\":{\"dateFrom\":\"2026-01-01\",\"dateTo\":\"2026-01-31\",\"currency\":\"USD\"}}")
                .andExpect(status().isOk());
        // Unknown argument key / bad currency -> 400 validation.
        call("POST", path, "{\"callId\":\"ov-3\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{\"nope\":1}}")
                .andExpect(status().isBadRequest());
        call("POST", path, "{\"callId\":\"ov-4\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{\"currency\":\"usd\"}}")
                .andExpect(status().isBadRequest());
        // Invalid callId -> 400.
        call("POST", path, "{\"callId\":\"bad call!\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void permissionGateUsesRequesterAndToolDomainPermission() throws Exception {
        Seed memberSeed = seed("MEMBER", false);
        String memberPath = "/internal/v1/agent-runs/" + memberSeed.runId() + "/tool-calls";
        // MEMBER has ai:run but not analytics:read -> 403, no step created.
        call("POST", memberPath,
                "{\"callId\":\"m-1\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}")
                .andExpect(status().isForbidden());
        assertEquals(0, count("SELECT COUNT(*) FROM agent_run_steps WHERE run_id = ?", memberSeed.runId()));
        assertEquals("AGENT_TOOL_NOT_ALLOWED", lastErrorBody(memberPath,
                "{\"callId\":\"m-1\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}"));
        // content stubs are explicit NOT_IMPLEMENTED (501): the ai:run gate passed (it is
        // not a 403) and the failure is the declared stub, never a fake success.
        call("POST", memberPath,
                "{\"callId\":\"m-2\",\"toolCode\":\"content.create_draft_version\",\"arguments\":{}}")
                .andExpect(status().isNotImplemented());
        MvcResult stub = call("POST", memberPath,
                "{\"callId\":\"m-2\",\"toolCode\":\"content.create_draft_version\",\"arguments\":{}}")
                .andExpect(status().isNotImplemented()).andReturn();
        assertEquals("AGENT_TOOL_NOT_IMPLEMENTED", String.valueOf(parse(stub).get("code")));
    }

    @Test
    void whitelistRunSafeClassUnknownToolAndInactiveRunAreEnforced() throws Exception {
        Seed seed = seed("OWNER", false);
        String path = "/internal/v1/agent-runs/" + seed.runId() + "/tool-calls";
        // Not in the version whitelist.
        call("POST", path, "{\"callId\":\"w-1\",\"toolCode\":\"affiliate.get_offer\",\"arguments\":{}}")
                .andExpect(status().isForbidden());
        // HIGH write tool is whitelisted but never run-callable (P0-05 B8).
        call("POST", path, "{\"callId\":\"w-2\",\"toolCode\":\"campaign.update_budget\",\"arguments\":{}}")
                .andExpect(status().isForbidden());
        // Unknown tool code.
        call("POST", path, "{\"callId\":\"w-3\",\"toolCode\":\"no.such.tool\",\"arguments\":{}}")
                .andExpect(status().isNotFound());
        // Stub content handler is explicit NOT_IMPLEMENTED (501), never a fake success.
        call("POST", path, "{\"callId\":\"w-4\",\"toolCode\":\"content.get_asset_context\",\"arguments\":{}}")
                .andExpect(status().isNotImplemented());
        // Run no longer RUNNING -> 409.
        jdbc.update("UPDATE agent_runs SET status = 'SUCCEEDED', finished_at = now() WHERE id = ?", seed.runId());
        call("POST", path, "{\"callId\":\"w-5\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}")
                .andExpect(status().isConflict());
        // Invalid runId -> 404.
        call("POST", "/internal/v1/agent-runs/not-a-uuid/tool-calls",
                "{\"callId\":\"w-6\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}")
                .andExpect(status().isNotFound());
    }

    @Test
    void callIdConflictsAndInProgressAreRejected() throws Exception {
        Seed seed = seed("OWNER", false);
        String path = "/internal/v1/agent-runs/" + seed.runId() + "/tool-calls";
        call("POST", path, "{\"callId\":\"c-1\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}")
                .andExpect(status().isOk());
        // Same callId with different arguments or a different tool -> 409.
        call("POST", path, "{\"callId\":\"c-1\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{\"currency\":\"USD\"}}")
                .andExpect(status().isConflict());
        call("POST", path, "{\"callId\":\"c-1\",\"toolCode\":\"content.create_draft_version\",\"arguments\":{}}")
                .andExpect(status().isConflict());
        // A step stuck in STARTED (in-flight) -> 409, never a second execution.
        String digest = ToolGatewayService.callDigest("analytics.get_overview", Map.of(), seed.runId(), "c-2",
                seed.taskId(), seed.versionId());
        jdbc.update("""
                INSERT INTO agent_run_steps
                    (workspace_id, task_id, run_id, step_index, step_type, status, tool_code, call_id,
                     name, input_digest, started_at)
                VALUES (?, ?, ?, 2, 'TOOL_CALL', 'STARTED', 'analytics.get_overview', 'c-2', 'Get Analytics Overview', ?, now())
                """, seed.workspaceId(), seed.taskId(), seed.runId(), digest);
        call("POST", path, "{\"callId\":\"c-2\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}")
                .andExpect(status().isConflict());
    }

    // ------------------------------------------------------------- approvals

    @Test
    void approvalFlowRequestsThenExecutesOnceAfterApprove() throws Exception {
        Seed seed = seed("OWNER", true);
        UserAccount approver = createActiveUser("approver");
        createMembership(approver, workspace(seed.workspaceId()), "OWNER");
        String path = "/internal/v1/agent-runs/" + seed.runId() + "/tool-calls";
        String body = "{\"callId\":\"ap-1\",\"toolCode\":\"" + APPROVAL_TOOL + "\",\"arguments\":{\"amount\":10}}";

        MvcResult first = call("POST", path, body).andExpect(status().isAccepted()).andReturn();
        Map<String, Object> pending = parse(first);
        assertEquals("APPROVAL_PENDING", pending.get("status"));
        String approvalId = String.valueOf(pending.get("approvalId"));
        assertEquals("WAITING_APPROVAL", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, seed.taskId()));
        assertEquals("WAITING", jdbc.queryForObject(
                "SELECT status FROM agent_run_steps WHERE run_id = ? AND call_id = 'ap-1'", String.class, seed.runId()));
        assertEquals(1, count("SELECT approval_count FROM agent_runs WHERE id = ?", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_APPROVAL_REQUESTED'", seed.workspaceId()));

        // Repeat without approvalId -> same approval, no duplicate approval row.
        MvcResult repeat = call("POST", path, body).andExpect(status().isAccepted()).andReturn();
        assertEquals(approvalId, String.valueOf(parse(repeat).get("approvalId")));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_approvals WHERE workspace_id = ?", seed.workspaceId()));

        // Polling endpoints.
        call("GET", "/internal/v1/agent-runs/" + seed.runId() + "/approvals/" + approvalId, null)
                .andExpect(status().isOk());
        Map<String, Object> poll = parse(call("GET", path + "/ap-1", null).andExpect(status().isOk()).andReturn());
        assertEquals("WAITING", poll.get("status"));
        assertEquals(approvalId, String.valueOf(poll.get("approvalId")));

        // Still pending: retry with approvalId -> 409, no execution.
        call("POST", path, "{\"callId\":\"ap-1\",\"toolCode\":\"" + APPROVAL_TOOL
                + "\",\"arguments\":{\"amount\":10},\"approvalId\":\"" + approvalId + "\"}")
                .andExpect(status().isConflict());
        // Self-approval is refused (requester == approver).
        assertThrows(AgentApprovalNotAvailableException.class,
                () -> approvalService.approve(seed.workspaceId(), seed.userId(), UUID.fromString(approvalId), "self"));
        // A different OWNER approves.
        approvalService.approve(seed.workspaceId(), approver.getId(), UUID.fromString(approvalId), "ok");
        assertEquals("APPROVED", jdbc.queryForObject(
                "SELECT status FROM agent_approvals WHERE id = ?", String.class, UUID.fromString(approvalId)));
        assertEquals("RUNNING", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, seed.taskId()));

        // Retry with approvalId executes exactly once (write tool -> AGENT_TOOL_CALLED audit).
        String approvedBody = "{\"callId\":\"ap-1\",\"toolCode\":\"" + APPROVAL_TOOL
                + "\",\"arguments\":{\"amount\":10},\"approvalId\":\"" + approvalId + "\"}";
        MvcResult executed = call("POST", path, approvedBody).andExpect(status().isOk()).andReturn();
        assertEquals("SUCCEEDED", parse(executed).get("status"));
        assertEquals("CONSUMED", jdbc.queryForObject(
                "SELECT status FROM agent_approvals WHERE id = ?", String.class, UUID.fromString(approvalId)));
        assertEquals("SUCCEEDED", jdbc.queryForObject(
                "SELECT status FROM agent_run_steps WHERE run_id = ? AND call_id = 'ap-1'", String.class, seed.runId()));
        assertEquals(1, count("SELECT tool_call_count FROM agent_runs WHERE id = ?", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_APPROVAL_APPROVED'", seed.workspaceId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TOOL_CALLED'", seed.workspaceId()));
        // Audit metadata is whitelisted scalars only.
        String metadata = jdbc.queryForObject(
                "SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TOOL_CALLED'",
                String.class, seed.workspaceId());
        assertTrue(metadata.contains("toolCode"));
        assertFalse(metadata.contains("amount")); // no raw arguments in audit

        // Replay after consumption returns the stored result (no second execution).
        call("POST", path, approvedBody).andExpect(status().isOk());
        assertEquals(1, count("SELECT tool_call_count FROM agent_runs WHERE id = ?", seed.runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TOOL_CALLED'", seed.workspaceId()));
        // Changed arguments with the same approval -> 409.
        call("POST", path, "{\"callId\":\"ap-1\",\"toolCode\":\"" + APPROVAL_TOOL
                + "\",\"arguments\":{\"amount\":99},\"approvalId\":\"" + approvalId + "\"}")
                .andExpect(status().isConflict());
        // Same approval with another callId -> 409 (no approval for that call).
        call("POST", path, "{\"callId\":\"ap-2\",\"toolCode\":\"" + APPROVAL_TOOL
                + "\",\"arguments\":{\"amount\":10},\"approvalId\":\"" + approvalId + "\"}")
                .andExpect(status().isConflict());
    }

    @Test
    void rejectedExpiredAndCancelledApprovalsNeverExecute() throws Exception {
        // Rejected.
        Seed rejectedSeed = seed("OWNER", true);
        UserAccount approver = createActiveUser("approver");
        createMembership(approver, workspace(rejectedSeed.workspaceId()), "OWNER");
        String rejectedPath = "/internal/v1/agent-runs/" + rejectedSeed.runId() + "/tool-calls";
        String rejectedBody = "{\"callId\":\"r-1\",\"toolCode\":\"" + APPROVAL_TOOL + "\",\"arguments\":{}}";
        String rejectedApproval = String.valueOf(parse(call("POST", rejectedPath, rejectedBody)
                .andExpect(status().isAccepted()).andReturn()).get("approvalId"));
        approvalService.reject(rejectedSeed.workspaceId(), approver.getId(), UUID.fromString(rejectedApproval), "no");
        call("POST", rejectedPath, "{\"callId\":\"r-1\",\"toolCode\":\"" + APPROVAL_TOOL
                + "\",\"arguments\":{},\"approvalId\":\"" + rejectedApproval + "\"}")
                .andExpect(status().isConflict());
        assertEquals("REJECTED", jdbc.queryForObject(
                "SELECT status FROM agent_approvals WHERE id = ?", String.class, UUID.fromString(rejectedApproval)));
        assertEquals("RUNNING", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, rejectedSeed.taskId()));

        // Expired: approval PENDING past expires_at -> lazy expiry on retry, no execution.
        Seed expiredSeed = seed("OWNER", true);
        UserAccount approver2 = createActiveUser("approver");
        createMembership(approver2, workspace(expiredSeed.workspaceId()), "OWNER");
        String expiredPath = "/internal/v1/agent-runs/" + expiredSeed.runId() + "/tool-calls";
        String expiredBody = "{\"callId\":\"e-1\",\"toolCode\":\"" + APPROVAL_TOOL + "\",\"arguments\":{}}";
        String expiredApproval = String.valueOf(parse(call("POST", expiredPath, expiredBody)
                .andExpect(status().isAccepted()).andReturn()).get("approvalId"));
        jdbc.update("UPDATE agent_approvals SET expires_at = now() - interval '1 minute' WHERE id = ?",
                UUID.fromString(expiredApproval));
        call("POST", expiredPath, "{\"callId\":\"e-1\",\"toolCode\":\"" + APPROVAL_TOOL
                + "\",\"arguments\":{},\"approvalId\":\"" + expiredApproval + "\"}")
                .andExpect(status().isConflict());
        assertEquals("EXPIRED", jdbc.queryForObject(
                "SELECT status FROM agent_approvals WHERE id = ?", String.class, UUID.fromString(expiredApproval)));
        assertEquals("WAITING", jdbc.queryForObject(
                "SELECT status FROM agent_run_steps WHERE run_id = ? AND call_id = 'e-1'", String.class, expiredSeed.runId()));

        // Cancelled task: cancelTask cancels the pending approval + closes the waiting step.
        Seed cancelSeed = seed("OWNER", true);
        String cancelPath = "/internal/v1/agent-runs/" + cancelSeed.runId() + "/tool-calls";
        String cancelBody = "{\"callId\":\"x-1\",\"toolCode\":\"" + APPROVAL_TOOL + "\",\"arguments\":{}}";
        String cancelApproval = String.valueOf(parse(call("POST", cancelPath, cancelBody)
                .andExpect(status().isAccepted()).andReturn()).get("approvalId"));
        taskService.cancelTask(cancelSeed.workspaceId(), cancelSeed.userId(), cancelSeed.taskId(), "stop");
        assertEquals("CANCELLED", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, cancelSeed.taskId()));
        assertEquals("CANCELLED", jdbc.queryForObject(
                "SELECT status FROM agent_approvals WHERE id = ?", String.class, UUID.fromString(cancelApproval)));
        assertEquals("DENIED", jdbc.queryForObject(
                "SELECT status FROM agent_run_steps WHERE run_id = ? AND call_id = 'x-1'", String.class, cancelSeed.runId()));
        call("POST", cancelPath, "{\"callId\":\"x-1\",\"toolCode\":\"" + APPROVAL_TOOL
                + "\",\"arguments\":{},\"approvalId\":\"" + cancelApproval + "\"}")
                .andExpect(status().isConflict());
    }

    // ---------------------------------------------------------- runtime-spec

    @Test
    void runtimeSpecExposesPromptAndRunSafeToolsOnly() throws Exception {
        Seed seed = seed("OWNER", false);
        MvcResult result = call("GET", "/internal/v1/agents/" + seed.versionId() + "/runtime-spec", null)
                .andExpect(status().isOk()).andReturn();
        String body = body(result);
        assertTrue(body.contains("\"model\":\"gpt-test\""));
        assertTrue(body.contains("\"content\":\"Do {{task}}\""));
        assertTrue(body.contains("analytics.get_overview"));
        assertTrue(body.contains("content.create_draft_version"));
        // Explicit stub handlers are advertised as unsupported; the real adapter is supported.
        assertTrue(body.contains("\"supported\":true"));
        assertTrue(body.contains("\"supported\":false"));
        assertFalse(body.contains("campaign.update_budget"), "HIGH write tools must not be exposed to the runtime");
        assertFalse(body.contains("handler_key"), "handler keys must never be exposed");
        assertEquals("no-store", result.getResponse().getHeader("Cache-Control"));
        // Unknown version -> 404.
        call("GET", "/internal/v1/agents/" + UUID.randomUUID() + "/runtime-spec", null)
                .andExpect(status().isNotFound());
    }

    // --------------------------------------------------------------- helpers

    private record Seed(UUID workspaceId, UUID userId, UUID agentId, UUID versionId, UUID promptId,
                        UUID taskId, UUID runId) {
    }

    private Seed seed(String roleCode, boolean withApprovalTool) {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace("AI Gate WS", "gate-" + UUID.randomUUID()));
        UserAccount user = createActiveUser("gate");
        createMembership(user, workspace, roleCode);
        UUID wsId = workspace.getId();
        UUID userId = user.getId();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        ensureApprovalTool();
        UUID agentId = jdbc.queryForObject(
                "INSERT INTO agents (workspace_id, code, name, created_by) VALUES (?, ?, 'Gate Agent', ?) RETURNING id",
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
                        '{"type":"object"}'::jsonb, 300, 1000, 0.5, ?, now())
                RETURNING id
                """, UUID.class, wsId, agentId, promptId, userId);
        List<String> toolCodes = withApprovalTool
                ? List.of("analytics.get_overview", "content.create_draft_version",
                "content.get_asset_context", "campaign.update_budget", APPROVAL_TOOL)
                : List.of("analytics.get_overview", "content.create_draft_version",
                "content.get_asset_context", "campaign.update_budget");
        for (String toolCode : toolCodes) {
            jdbc.update("""
                    INSERT INTO agent_version_tools (agent_version_id, tool_id, workspace_id)
                    SELECT ?, id, ? FROM agent_tools WHERE code = ?
                    """, versionId, wsId, toolCode);
        }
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
        return new Seed(wsId, userId, agentId, versionId, promptId, taskId, runId);
    }

    private void ensureApprovalTool() {
        jdbc.update("""
                INSERT INTO agent_tools
                    (code, name, description, risk_level, side_effect, requires_approval, input_schema, handler_key)
                VALUES (?, 'Test Approval Tool', 'gateway test tool', 'MEDIUM', 'WRITE', true,
                        '{"type":"object"}'::jsonb, ?)
                ON CONFLICT (code) DO NOTHING
                """, APPROVAL_TOOL, APPROVAL_TOOL);
    }

    private Workspace workspace(UUID workspaceId) {
        return workspaceRepository.findById(workspaceId).orElseThrow();
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(prefix + "-" + UUID.randomUUID() + "@example.test",
                "Gate " + prefix, passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private void createMembership(UserAccount user, Workspace workspace, String roleCode) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        membershipRepository.saveAndFlush(membership);
    }

    private ResultActions call(String method, String path, String body) throws Exception {
        String signBody = body == null ? "" : body;
        return call(method, path, body, SERVICE_ID, Instant.now().getEpochSecond(), nonce(), signBody, SECRET);
    }

    private ResultActions call(
            String method, String path, String body, String serviceId, long timestamp, String nonceValue,
            String signedBody, String secret) throws Exception {
        String signature = HttpAgentRuntimeClient.sign(
                secret, serviceId, Long.toString(timestamp), nonceValue, method, path,
                signedBody.getBytes(StandardCharsets.UTF_8));
        MockHttpServletRequestBuilder builder = "GET".equals(method)
                ? get(path)
                : post(path).contentType(MediaType.APPLICATION_JSON)
                .content((body == null ? "" : body).getBytes(StandardCharsets.UTF_8));
        builder.header("X-AO-Service-Id", serviceId)
                .header("X-AO-Timestamp", Long.toString(timestamp))
                .header("X-AO-Nonce", nonceValue)
                .header("X-AO-Signature", signature);
        return mockMvc.perform(builder);
    }

    private String lastErrorBody(String path, String body) throws Exception {
        MvcResult result = call("POST", path, body).andReturn();
        Object code = JsonPath.read(body(result), "$.code");
        return String.valueOf(code);
    }

    private Map<String, Object> parse(MvcResult result) throws Exception {
        return JsonPath.read(body(result), "$");
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String nonce() {
        return (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "");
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
                Path directory = Files.createTempDirectory("affiliateos-ai-gateway-jwt-");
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
