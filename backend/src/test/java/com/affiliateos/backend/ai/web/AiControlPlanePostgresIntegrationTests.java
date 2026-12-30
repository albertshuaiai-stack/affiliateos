package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.domain.AgentApproval;
import com.affiliateos.backend.ai.domain.ApprovalDraft;
import com.affiliateos.backend.ai.domain.OperationClass;
import com.affiliateos.backend.ai.domain.RiskLevel;
import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class AiControlPlanePostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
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

        TestJwtKeys keys = TestJwtKeysHolder.INSTANCE;
        registry.add("affiliateos.security.jwt.private-key-path", () -> keys.privateKeyPath().toString());
        registry.add("affiliateos.security.jwt.public-key-path", () -> keys.publicKeyPath().toString());
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtEncoder jwtEncoder;
    @Autowired
    private UserAccountRepository userAccountRepository;
    @Autowired
    private WorkspaceRepository workspaceRepository;
    @Autowired
    private WorkspaceMembershipRepository membershipRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private AgentApprovalRepository approvalRepository;

    @Test
    void agentPromptAndVersionLifecycleWithPermissionsAndAudit() throws Exception {
        Workspace workspace = createWorkspace("ai-lifecycle");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");

        // 401 without a JWT.
        mockMvc.perform(get(BASE + "/agents", workspace.getId()))
                .andExpect(status().isUnauthorized());

        // MEMBER cannot manage agents (ai:manage is OWNER/ADMIN only).
        mockMvc.perform(post(BASE + "/agents", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"content_writer\",\"name\":\"Content Writer\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        String created = mockMvc.perform(post(BASE + "/agents", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"content_writer\",\"name\":\"Content Writer\",\"description\":\"d\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("content_writer"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        UUID agentId = UUID.fromString(JsonPath.read(created, "$.id"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_CREATED"));

        // Duplicate code -> 409 DATA_CONFLICT.
        mockMvc.perform(post(BASE + "/agents", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"content_writer\",\"name\":\"Again\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));

        // MEMBER can read agents (ai:read).
        mockMvc.perform(get(BASE + "/agents", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].code").value("content_writer"))
                .andExpect(jsonPath("$.totalElements").value(1));

        // ADMIN can update the agent.
        mockMvc.perform(put(BASE + "/agents/{agentId}", workspace.getId(), agentId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Content Writer v2\",\"description\":\"updated\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Content Writer v2"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_UPDATED"));

        // Prompt create + publish.
        String promptCreated = mockMvc.perform(post(BASE + "/prompts", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"content_writer\",\"name\":\"Writer\",\"content\":\"Write about {{brief}}\","
                                + "\"variables\":[{\"name\":\"brief\",\"required\":true,\"type\":\"string\"}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.prompt.status").value("DRAFT"))
                .andExpect(jsonPath("$.prompt.version").value(1))
                .andReturn().getResponse().getContentAsString();
        UUID promptId = UUID.fromString(JsonPath.read(promptCreated, "$.prompt.id"));
        mockMvc.perform(post(BASE + "/prompts/{promptVersionId}/publish", workspace.getId(), promptId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prompt.status").value("PUBLISHED"));
        assertEquals(1, auditCount(workspace.getId(), "PROMPT_VERSION_PUBLISHED"));
        // Prompt list never exposes the template content.
        mockMvc.perform(get(BASE + "/prompts", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].code").value("content_writer"))
                .andExpect(jsonPath("$.content[0].content").doesNotExist());
        // Prompt detail exposes content to ai:read.
        mockMvc.perform(get(BASE + "/prompts/{promptVersionId}", workspace.getId(), promptId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Write about {{brief}}"));

        // Agent version draft + publish.
        String versionCreated = mockMvc.perform(post(BASE + "/agents/{agentId}/versions", workspace.getId(), agentId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"promptVersionId\":\"" + promptId + "\",\"model\":\"gpt-test\","
                                + "\"modelParams\":{\"temperature\":0},\"inputSchema\":{\"type\":\"object\"},"
                                + "\"outputSchema\":{\"type\":\"object\"},\"timeoutSeconds\":300,"
                                + "\"maxTokens\":1000,\"maxCost\":0.5,"
                                + "\"toolCodes\":[\"analytics.get_overview\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version.version").value(1))
                .andExpect(jsonPath("$.version.status").value("DRAFT"))
                .andExpect(jsonPath("$.toolCodes[0]").value("analytics.get_overview"))
                .andReturn().getResponse().getContentAsString();
        assertEquals(1, auditCount(workspace.getId(), "AGENT_VERSION_CREATED"));
        UUID versionId = UUID.fromString(JsonPath.read(versionCreated, "$.version.id"));
        mockMvc.perform(post(BASE + "/agents/{agentId}/versions/1/publish", workspace.getId(), agentId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version.status").value("PUBLISHED"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_VERSION_PUBLISHED"));
        mockMvc.perform(get(BASE + "/agents/{agentId}/versions/1", workspace.getId(), agentId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.toolCodes[0]").value("analytics.get_overview"));
        mockMvc.perform(post(BASE + "/agents/{agentId}/versions/1/publish", workspace.getId(), agentId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());

        // Tool directory hides handler_key.
        mockMvc.perform(get(BASE + "/agent-tools", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(9))
                .andExpect(jsonPath("$.content[0].handlerKey").doesNotExist());

        // Archive agent (idempotence guard -> 409), audit recorded once.
        mockMvc.perform(post(BASE + "/agents/{agentId}/archive", workspace.getId(), agentId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
        mockMvc.perform(post(BASE + "/agents/{agentId}/archive", workspace.getId(), agentId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AGENT_STATE"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_ARCHIVED"));
    }

    @Test
    void taskCreateIsIdempotentAndControlEnqueuesOutbox() throws Exception {
        Workspace workspace = createWorkspace("ai-tasks");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        AgentSetup setup = publishAgent(workspace, owner, "agent_tasks");
        UUID agentId = setup.agentId();

        // MEMBER can create tasks (ai:run).
        mockMvc.perform(post(BASE + "/agent-tasks", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .header("Idempotency-Key", "member-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + agentId + "\",\"input\":{\"brief\":\"member\"}}"))
                .andExpect(status().isCreated());

        String body = "{\"agentId\":\"" + agentId + "\",\"input\":{\"brief\":\"hi\"},\"timeoutSeconds\":120}";
        String created = mockMvc.perform(post(BASE + "/agent-tasks", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .header("Idempotency-Key", "task-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.agentVersionId").value(setup.versionId().toString()))
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(JsonPath.read(created, "$.id"));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_task_outbox WHERE task_id = ? AND event_type = 'DISPATCH_RUN'", taskId));
        // Member's task + owner's task => two AGENT_TASK_CREATED audits.
        assertEquals(2, auditCount(workspace.getId(), "AGENT_TASK_CREATED"));

        // Same key + same payload -> 200 replay with the same task, no second outbox/audit.
        mockMvc.perform(post(BASE + "/agent-tasks", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .header("Idempotency-Key", "task-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(taskId.toString()));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_task_outbox WHERE task_id = ? AND event_type = 'DISPATCH_RUN'", taskId));
        // Member's task + owner's task => two AGENT_TASK_CREATED audits.
        assertEquals(2, auditCount(workspace.getId(), "AGENT_TASK_CREATED"));

        // Same key + different payload -> 409 IDEMPOTENCY_KEY_CONFLICT.
        mockMvc.perform(post(BASE + "/agent-tasks", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .header("Idempotency-Key", "task-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + agentId + "\",\"input\":{\"brief\":\"different\"}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_CONFLICT"));

        // Missing Idempotency-Key -> 400 VALIDATION_FAILED.
        mockMvc.perform(post(BASE + "/agent-tasks", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // timeoutSeconds above the version limit -> 400.
        mockMvc.perform(post(BASE + "/agent-tasks", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .header("Idempotency-Key", "task-key-timeout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + agentId + "\",\"timeoutSeconds\":9999}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // List omits input bodies; detail includes them.
        mockMvc.perform(get(BASE + "/agent-tasks", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].input").doesNotExist());
        mockMvc.perform(get(BASE + "/agent-tasks/{taskId}", workspace.getId(), taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.id").value(taskId.toString()))
                .andExpect(jsonPath("$.input.brief").value("hi"))
                .andExpect(jsonPath("$.latestRun").doesNotExist());

        // pause -> PAUSED + PAUSE_RUN; second pause -> 409; resume -> QUEUED + RESUME_RUN.
        mockMvc.perform(post(BASE + "/agent-tasks/{taskId}/pause", workspace.getId(), taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"));
        mockMvc.perform(post(BASE + "/agent-tasks/{taskId}/pause", workspace.getId(), taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AGENT_TASK_STATE"));
        mockMvc.perform(post(BASE + "/agent-tasks/{taskId}/resume", workspace.getId(), taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"));
        assertEquals(1, outboxCount(taskId, "PAUSE_RUN"));
        assertEquals(1, outboxCount(taskId, "RESUME_RUN"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_TASK_PAUSED"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_TASK_RESUMED"));

        // cancel is idempotent (second call 200, no second audit/outbox), CANCELLED cannot be retried.
        mockMvc.perform(post(BASE + "/agent-tasks/{taskId}/cancel", workspace.getId(), taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"no longer needed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(post(BASE + "/agent-tasks/{taskId}/cancel", workspace.getId(), taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertEquals(1, outboxCount(taskId, "CANCEL_RUN"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_TASK_CANCELLED"));
        mockMvc.perform(post(BASE + "/agent-tasks/{taskId}/retry", workspace.getId(), taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AGENT_TASK_STATE"));

        // FAILED/TIMED_OUT tasks can be retried; retry re-enqueues DISPATCH_RUN.
        jdbcTemplate.update("UPDATE agent_tasks SET status = 'FAILED', failure_code = 'MODEL_TIMEOUT', "
                + "finished_at = now() WHERE id = ?", taskId);
        mockMvc.perform(post(BASE + "/agent-tasks/{taskId}/retry", workspace.getId(), taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.failureCode").doesNotExist());
        assertEquals(2, outboxCount(taskId, "DISPATCH_RUN"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_TASK_RETRIED"));
    }

    @Test
    void approvalsRequireApprovePermissionAndForbidSelfApproval() throws Exception {
        Workspace workspace = createWorkspace("ai-approvals");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");

        AgentApproval first = saveApproval(workspace, owner, "req-1", Instant.now().plus(Duration.ofHours(24)));
        AgentApproval second = saveApproval(workspace, owner, "req-2", Instant.now().plus(Duration.ofHours(24)));
        AgentApproval expired = saveApproval(workspace, owner, "req-3", Instant.now().plus(Duration.ofHours(24)));
        jdbcTemplate.update("UPDATE agent_approvals SET expires_at = now() - interval '1 minute' WHERE id = ?",
                expired.getId());

        // Approval surface is Decision domain: MEMBER -> 403.
        mockMvc.perform(get(BASE + "/agent-approvals", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        // ADMIN can list and read; raw payload is not exposed, only the redacted preview.
        mockMvc.perform(get(BASE + "/agent-approvals", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].actionType").value("campaign.budget.update"))
                .andExpect(jsonPath("$.content[0].payload").doesNotExist())
                .andExpect(jsonPath("$.content[0].approvalPreview.preview").value("redacted"));
        mockMvc.perform(get(BASE + "/agent-approvals/{approvalId}", workspace.getId(), first.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.payloadDigest").value(SHA));

        // Self-approval is rejected (actor == requester == owner).
        mockMvc.perform(post(BASE + "/agent-approvals/{approvalId}/approve", workspace.getId(), first.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"self\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AGENT_APPROVAL_NOT_AVAILABLE"));

        // ADMIN approves once; a second decision is rejected.
        mockMvc.perform(post(BASE + "/agent-approvals/{approvalId}/approve", workspace.getId(), first.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"ok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.approverUserId").value(admin.getId().toString()));
        mockMvc.perform(post(BASE + "/agent-approvals/{approvalId}/approve", workspace.getId(), first.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AGENT_APPROVAL_NOT_AVAILABLE"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_APPROVAL_APPROVED"));

        // Reject path.
        mockMvc.perform(post(BASE + "/agent-approvals/{approvalId}/reject", workspace.getId(), second.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
        assertEquals(1, auditCount(workspace.getId(), "AGENT_APPROVAL_REJECTED"));

        // Expired approvals cannot be decided (409 AGENT_APPROVAL_EXPIRED).
        mockMvc.perform(post(BASE + "/agent-approvals/{approvalId}/approve", workspace.getId(), expired.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AGENT_APPROVAL_EXPIRED"));

        // Approval of another workspace is not visible through this workspace (404, no existence leak).
        Workspace other = createWorkspace("ai-approvals-other");
        UserAccount otherOwner = createActiveUser("other");
        createMembership(otherOwner, other, "OWNER");
        mockMvc.perform(get(BASE + "/agent-approvals/{approvalId}", other.getId(), first.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AGENT_APPROVAL_NOT_FOUND"));
    }

    @Test
    void usageAggregatesAndRunQueries() throws Exception {
        Workspace workspace = createWorkspace("ai-usage");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        AgentSetup setup = publishAgent(workspace, owner, "agent_usage");

        String created = mockMvc.perform(post(BASE + "/agent-tasks", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .header("Idempotency-Key", "usage-task")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + setup.agentId() + "\",\"input\":{\"brief\":\"usage\"}}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(JsonPath.read(created, "$.id"));

        UUID runId = jdbcTemplate.queryForObject("""
                INSERT INTO agent_runs (workspace_id, task_id, attempt, status, agent_version_id, prompt_version_id,
                                        model, cost_currency, started_at)
                VALUES (?, ?, 1, 'SUCCEEDED', ?, ?, 'gpt-test', 'USD', now())
                RETURNING id
                """, UUID.class, workspace.getId(), taskId, setup.versionId(), setup.promptVersionId());
        jdbcTemplate.update("""
                INSERT INTO agent_run_steps (workspace_id, task_id, run_id, step_index, step_type, status, name,
                                             started_at, finished_at, duration_ms)
                VALUES (?, ?, ?, 1, 'MODEL_CALL', 'SUCCEEDED', 'gpt-test', now(), now(), 5)
                """, workspace.getId(), taskId, runId);
        insertUsage(workspace.getId(), taskId, runId, 10, 5, 15, "0.010000");
        insertUsage(workspace.getId(), taskId, runId, 20, 10, 30, "0.020000");

        mockMvc.perform(get(BASE + "/agent-tasks/{taskId}/runs", workspace.getId(), taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].attempt").value(1))
                .andExpect(jsonPath("$.content[0].status").value("SUCCEEDED"));
        mockMvc.perform(get(BASE + "/agent-runs/{runId}", workspace.getId(), runId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(runId.toString()))
                .andExpect(jsonPath("$.taskId").value(taskId.toString()));
        mockMvc.perform(get(BASE + "/agent-runs/{runId}/steps", workspace.getId(), runId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].stepType").value("MODEL_CALL"));

        Instant from = Instant.now().minus(Duration.ofDays(1));
        Instant to = Instant.now().plus(Duration.ofDays(1));
        mockMvc.perform(get(BASE + "/agent-usage", workspace.getId())
                        .param("dateFrom", from.toString())
                        .param("dateTo", to.toString())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].model").value("gpt-test"))
                .andExpect(jsonPath("$.items[0].currency").value("USD"))
                .andExpect(jsonPath("$.items[0].promptTokens").value(30))
                .andExpect(jsonPath("$.items[0].completionTokens").value(15))
                .andExpect(jsonPath("$.items[0].totalTokens").value(45))
                .andExpect(jsonPath("$.items[0].calls").value(2));
        mockMvc.perform(get(BASE + "/agent-usage", workspace.getId())
                        .param("dateFrom", to.toString())
                        .param("dateTo", from.toString())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    // ---------------------------------------------------------------- helpers

    private record AgentSetup(UUID agentId, UUID versionId, UUID promptVersionId) {
    }

    private AgentSetup publishAgent(Workspace workspace, UserAccount owner, String code) throws Exception {
        String agentBody = mockMvc.perform(post(BASE + "/agents", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"name\":\"Agent " + code + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID agentId = UUID.fromString(JsonPath.read(agentBody, "$.id"));
        String promptCreated = mockMvc.perform(post(BASE + "/prompts", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"prompt_" + code + "\",\"name\":\"Prompt\","
                                + "\"content\":\"Summarize {{brief}}\","
                                + "\"variables\":[{\"name\":\"brief\",\"required\":true,\"type\":\"string\"}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID promptId = UUID.fromString(JsonPath.read(promptCreated, "$.prompt.id"));
        mockMvc.perform(post(BASE + "/prompts/{promptVersionId}/publish", workspace.getId(), promptId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk());
        String versionCreated = mockMvc.perform(post(BASE + "/agents/{agentId}/versions", workspace.getId(), agentId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"promptVersionId\":\"" + promptId + "\",\"model\":\"gpt-test\","
                                + "\"inputSchema\":{\"type\":\"object\"},\"outputSchema\":{\"type\":\"object\"},"
                                + "\"timeoutSeconds\":300,\"maxTokens\":1000,\"maxCost\":0.5,"
                                + "\"toolCodes\":[\"analytics.get_overview\"]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID versionId = UUID.fromString(JsonPath.read(versionCreated, "$.version.id"));
        mockMvc.perform(post(BASE + "/agents/{agentId}/versions/1/publish", workspace.getId(), agentId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk());
        return new AgentSetup(agentId, versionId, promptId);
    }

    private AgentApproval saveApproval(Workspace workspace, UserAccount requester, String actionRequestId, Instant expiresAt) {
        AgentApproval approval = AgentApproval.create(new ApprovalDraft(
                workspace.getId(), null, actionRequestId, "campaign.budget.update", "campaign.update_budget",
                OperationClass.FINANCIAL_ACTION, requester.getId(), requester.getId(), "CAMPAIGN", UUID.randomUUID(),
                null, Map.of("status", "ACTIVE"), Map.of("actionType", "campaign.budget.update"),
                SHA, "v1", new BigDecimal("100.000000"), "CNY", "MONTHLY", "v1", RiskLevel.HIGH,
                expiresAt, Map.of("preview", "redacted"), null), Instant.now());
        return approvalRepository.saveAndFlush(approval);
    }

    private void insertUsage(UUID workspaceId, UUID taskId, UUID runId, int prompt, int completion, int total, String cost) {
        jdbcTemplate.update("""
                INSERT INTO model_usage_records
                    (workspace_id, task_id, run_id, provider, model, prompt_tokens, completion_tokens, total_tokens,
                     cost_amount, cost_currency, pricing_version, status, occurred_at)
                VALUES (?, ?, ?, 'mock', 'gpt-test', ?, ?, ?, ?::numeric, 'USD', 'v1', 'SUCCESS', now())
                """, workspaceId, taskId, runId, prompt, completion, total, cost);
    }

    private String bearerToken(UserAccount user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtTokenConstants.ISSUER)
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .id(UUID.randomUUID().toString())
                .audience(List.of(JwtTokenConstants.AUDIENCE))
                .claim("token_type", JwtTokenConstants.ACCESS_TOKEN_TYPE)
                .claim("email", user.getEmail())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").keyId(TEST_JWT_KEY_ID).build();
        return "Bearer " + jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace("HTTP " + prefix, prefix + "-" + UUID.randomUUID()));
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(prefix + "-" + UUID.randomUUID() + "@example.test",
                "HTTP " + prefix, passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private void createMembership(UserAccount user, Workspace workspace, String roleCode) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        membershipRepository.saveAndFlush(membership);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int outboxCount(UUID taskId, String eventType) {
        return count("SELECT COUNT(*) FROM agent_task_outbox WHERE task_id = ? AND event_type = ?", taskId, eventType);
    }

    private int auditCount(UUID workspaceId, String action) {
        return count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = ?", workspaceId, action);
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
                Path directory = Files.createTempDirectory("affiliateos-ai-http-jwt-");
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
