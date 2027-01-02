package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.InvalidAiDecisionStateException;
import com.affiliateos.backend.ai.application.HttpAgentRuntimeClient;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 4.8.7 Phase B Decision control plane (real PostgreSQL 16 + JWT RBAC):
 * list/detail/events for ai:approve only (ai:read/MEMBER never), record-level
 * accept/reject (no approval row, no execution, four-eyes, idempotent, state
 * conflicts), and Decisions created from run callback proposals.
 */
@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.ai.internal.enabled=true",
        "affiliateos.ai.internal.hmac-secret=" + AiDecisionPostgresIntegrationTests.SECRET,
        "affiliateos.ai.internal.allowed-service-ids=affiliateos-python"
})
@AutoConfigureMockMvc
@Testcontainers
class AiDecisionPostgresIntegrationTests {

    static final String SECRET = "test-internal-secret-0123456789";
    private static final String SERVICE_ID = "affiliateos-python";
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
    private AiDecisionService decisionService;

    @Test
    void decisionListDetailEventsAndPermissions() throws Exception {
        Workspace workspace = createWorkspace("ai-decisions");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        RunSeed seed = seedRun(workspace, owner);
        UUID campaignId = UUID.randomUUID();
        callback(seed, "SUCCEEDED", "{\"summary\":\"ok\"}",
                "[{\"actionType\":\"campaign.budget.update\",\"target\":{\"resourceType\":\"CAMPAIGN\","
                        + "\"resourceId\":\"" + campaignId + "\"},\"params\":{\"budget\":1},"
                        + "\"budgetImpact\":{\"amount\":1},\"expectedImpact\":{\"roas\":0.2},"
                        + "\"objective\":\"Optimize budget\",\"confidence\":0.9}]")
                .andExpect(status().isOk());

        // 401 without JWT; the Decision domain is ai:approve only (MEMBER -> 403 even with ai:read).
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(BASE + "/ai-decisions/{decisionId}", workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());

        // OWNER lists: summary only (no analysis/expected impact/proposed action/input snapshot).
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].actionType").value("campaign.budget.update"))
                .andExpect(jsonPath("$.content[0].status").value("PROPOSED"))
                .andExpect(jsonPath("$.content[0].operationClass").value("FINANCIAL_ACTION"))
                .andExpect(jsonPath("$.content[0].riskLevel").value("CRITICAL"))
                .andExpect(jsonPath("$.content[0].approvalRequirement").value("REQUIRED"))
                .andExpect(jsonPath("$.content[0].approvalStatus").value("PENDING"))
                .andExpect(jsonPath("$.content[0].executionStatus").value("NOT_STARTED"))
                .andExpect(jsonPath("$.content[0].origin").value("AI"))
                .andExpect(jsonPath("$.content[0].targetResourceType").value("CAMPAIGN"))
                .andExpect(jsonPath("$.content[0].analysisSummary").doesNotExist())
                .andExpect(jsonPath("$.content[0].proposedAction").doesNotExist())
                .andExpect(jsonPath("$.content[0].expectedImpact").doesNotExist())
                .andExpect(jsonPath("$.content[0].inputSnapshot").doesNotExist());

        // Filters (ADMIN): every filter matches / narrows correctly.
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .param("status", "PROPOSED")
                        .param("operationClass", "FINANCIAL_ACTION")
                        .param("riskLevel", "CRITICAL")
                        .param("actionType", "campaign.budget.update")
                        .param("targetResourceType", "CAMPAIGN")
                        .param("agentId", seed.agentId().toString())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .param("status", "REJECTED")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .param("actionType", "campaign.budget.increase")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .param("createdFrom", Instant.now().minusSeconds(3600).toString())
                        .param("createdTo", Instant.now().plusSeconds(3600).toString())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        // Invalid filters / paging / range -> 400 VALIDATION_FAILED.
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .param("status", "DONE")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .param("operationClass", "BAD")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .param("riskLevel", "BAD")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .param("size", "0")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isBadRequest());
        Instant now = Instant.now();
        mockMvc.perform(get(BASE + "/ai-decisions", workspace.getId())
                        .param("createdFrom", now.toString())
                        .param("createdTo", now.minusSeconds(60).toString())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isBadRequest());

        // Detail: full (redacted) decision with proposed action/expected impact/input snapshot.
        String decisionId = jdbc.queryForObject(
                "SELECT id::text FROM ai_decisions WHERE workspace_id = ?", String.class, workspace.getId());
        mockMvc.perform(get(BASE + "/ai-decisions/{decisionId}", workspace.getId(), decisionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.summary.id").value(decisionId))
                .andExpect(jsonPath("$.proposedAction.action_type").value("campaign.budget.update"))
                .andExpect(jsonPath("$.proposedAction.tool_code").value("campaign.update_budget"))
                .andExpect(jsonPath("$.expectedImpact.roas").value(0.2))
                .andExpect(jsonPath("$.budgetImpact.amount").value(1))
                .andExpect(jsonPath("$.inputSnapshot.source").value("AGENT_RUN"))
                .andExpect(jsonPath("$.actionPayloadDigest").isNotEmpty())
                .andExpect(jsonPath("$.policyVersion").value("v1"))
                .andExpect(jsonPath("$.executionStatus").doesNotExist());

        // Business-history events.
        mockMvc.perform(get(BASE + "/ai-decisions/{decisionId}/events", workspace.getId(), decisionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].eventType").value("CREATED"))
                .andExpect(jsonPath("$.content[0].actorType").value("SYSTEM"));

        // Unknown id -> 404 AI_DECISION_NOT_FOUND; cross-workspace id -> 404 (no existence leak).
        mockMvc.perform(get(BASE + "/ai-decisions/{decisionId}", workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AI_DECISION_NOT_FOUND"));
        mockMvc.perform(get(BASE + "/ai-decisions/{decisionId}/events", workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AI_DECISION_NOT_FOUND"));

        Workspace otherWorkspace = createWorkspace("ai-decisions-other");
        UserAccount otherAdmin = createActiveUser("otheradmin");
        createMembership(otherAdmin, otherWorkspace, "ADMIN");
        mockMvc.perform(get(BASE + "/ai-decisions/{decisionId}", otherWorkspace.getId(), decisionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherAdmin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AI_DECISION_NOT_FOUND"));
        mockMvc.perform(get(BASE + "/ai-decisions", otherWorkspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherAdmin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void acceptAndRejectAreRecordOnlyWithFourEyesAndIdempotency() throws Exception {
        Workspace workspace = createWorkspace("ai-decision-accept");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");

        // Run 1: two approval-required proposals (FINANCIAL_ACTION) by the OWNER.
        RunSeed firstRun = seedRun(workspace, owner);
        callback(firstRun, "SUCCEEDED", "{\"summary\":\"ok\"}",
                "[{\"actionType\":\"campaign.budget.update\",\"target\":{},\"params\":{\"budget\":1},"
                        + "\"objective\":\"raise budget\"},"
                        + "{\"actionType\":\"campaign.budget.update\",\"target\":{},\"params\":{\"budget\":2},"
                        + "\"objective\":\"raise budget more\"}]")
                .andExpect(status().isOk());
        List<String> budgetDecisions = jdbc.queryForList(
                "SELECT id::text FROM ai_decisions WHERE workspace_id = ? ORDER BY created_at, objective",
                String.class, workspace.getId());
        assertEquals(2, budgetDecisions.size());
        String acceptedId = budgetDecisions.get(0);
        String rejectedId = budgetDecisions.get(1);

        // Run 2: two non-approval PREPARE proposals (content draft; policy requires no approval).
        RunSeed secondRun = seedRun(workspace, owner);
        callback(secondRun, "SUCCEEDED", "{\"summary\":\"ok\"}",
                "[{\"actionType\":\"content.create_draft_version\",\"target\":{},\"params\":{\"brief\":\"a\"},"
                        + "\"objective\":\"draft a\"},"
                        + "{\"actionType\":\"content.create_draft_version\",\"target\":{},\"params\":{\"brief\":\"b\"},"
                        + "\"objective\":\"draft b\"}]")
                .andExpect(status().isOk());
        List<String> prepareDecisions = jdbc.queryForList(
                "SELECT id::text FROM ai_decisions WHERE workspace_id = ? AND operation_class = 'PREPARE' "
                        + "ORDER BY objective", String.class, workspace.getId());
        assertEquals(2, prepareDecisions.size());
        String prepareAccept = prepareDecisions.get(0);
        String prepareNoteTooLong = prepareDecisions.get(1);
        assertEquals("NOT_REQUIRED", jdbc.queryForObject(
                "SELECT approval_status FROM ai_decisions WHERE id = ?", String.class, UUID.fromString(prepareAccept)));

        // MEMBER cannot accept/reject (Decision domain requires ai:approve).
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/accept", workspace.getId(), acceptedId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        // Four-eyes: the requester (OWNER) cannot accept their own decision.
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/accept", workspace.getId(), acceptedId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"self\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AI_DECISION_SELF_APPROVAL_FORBIDDEN"));
        assertEquals("PROPOSED", jdbc.queryForObject(
                "SELECT status FROM ai_decisions WHERE id = ?", String.class, UUID.fromString(acceptedId)));

        // ADMIN accepts: recorded only - APPROVED = "accepted (record only)"; approvalStatus is
        // untouched (no approval record exists), executionAuthorized stays false, NOT executed.
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/accept", workspace.getId(), acceptedId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"looks good\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.summary.status").value("APPROVED"))
                .andExpect(jsonPath("$.summary.approvalStatus").value("PENDING"))
                .andExpect(jsonPath("$.summary.executionStatus").value("NOT_STARTED"))
                .andExpect(jsonPath("$.summary.executionAuthorized").value(false))
                .andExpect(jsonPath("$.summary.recordOnlyAcceptance").value(true));
        assertEquals(1, auditCount(workspace.getId(), "AI_DECISION_ACCEPTED"));
        // Audit metadata never carries the note text (redaction) and marks the record-only mode.
        String acceptMetadata = jdbc.queryForObject(
                "SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = 'AI_DECISION_ACCEPTED'",
                String.class, workspace.getId());
        assertTrue(!acceptMetadata.contains("looks good"), "accept note must not be in audit metadata");
        assertTrue(acceptMetadata.contains("recordOnly"));
        assertTrue(acceptMetadata.contains("\"executionAuthorized\": false")
                || acceptMetadata.contains("\"executionAuthorized\":false"));
        assertEquals(2, eventCount(acceptedId), "CREATED + PHASE_B_ACCEPTANCE comment");
        assertEquals(0, count("SELECT COUNT(*) FROM agent_approvals WHERE workspace_id = ?", workspace.getId()),
                "Phase B never creates approval rows");
        assertEquals(0, count("SELECT COUNT(*) FROM ai_decisions WHERE workspace_id = ? AND execution_ref IS NOT NULL",
                workspace.getId()), "nothing is executed");

        // Repeated accept is idempotent: 200, no extra audit/event.
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/accept", workspace.getId(), acceptedId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("APPROVED"));
        assertEquals(1, auditCount(workspace.getId(), "AI_DECISION_ACCEPTED"));
        assertEquals(2, eventCount(acceptedId));

        // An accepted decision cannot be rejected (409 INVALID_AI_DECISION_STATE).
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/reject", workspace.getId(), acceptedId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AI_DECISION_STATE"));

        // Reject path: recorded only, idempotent, and an accepted/rejected decision is final.
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/reject", workspace.getId(), rejectedId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"too risky\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("REJECTED"))
                .andExpect(jsonPath("$.summary.approvalStatus").value("PENDING"))
                .andExpect(jsonPath("$.summary.executionStatus").value("NOT_STARTED"))
                .andExpect(jsonPath("$.summary.executionAuthorized").value(false))
                .andExpect(jsonPath("$.summary.recordOnlyAcceptance").value(true));
        assertEquals(1, auditCount(workspace.getId(), "AI_DECISION_REJECTED"));
        String rejectMetadata = jdbc.queryForObject(
                "SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = 'AI_DECISION_REJECTED'",
                String.class, workspace.getId());
        assertTrue(!rejectMetadata.contains("too risky"), "reject note must not be in audit metadata");
        assertTrue(rejectMetadata.contains("recordOnly"));
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/reject", workspace.getId(), rejectedId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("REJECTED"));
        assertEquals(1, auditCount(workspace.getId(), "AI_DECISION_REJECTED"));
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/accept", workspace.getId(), rejectedId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AI_DECISION_STATE"));

        // Non-approval policy: acceptance keeps approvalStatus NOT_REQUIRED.
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/accept", workspace.getId(), prepareAccept)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.status").value("APPROVED"))
                .andExpect(jsonPath("$.summary.approvalStatus").value("NOT_REQUIRED"))
                .andExpect(jsonPath("$.summary.operationClass").value("PREPARE"))
                .andExpect(jsonPath("$.summary.riskLevel").value("LOW"))
                .andExpect(jsonPath("$.summary.executionAuthorized").value(false))
                .andExpect(jsonPath("$.summary.recordOnlyAcceptance").value(true));

        // Note > 500 characters -> 400 VALIDATION_FAILED, decision unchanged.
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/accept", workspace.getId(), prepareNoteTooLong)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"" + "n".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertEquals("PROPOSED", jdbc.queryForObject(
                "SELECT status FROM ai_decisions WHERE id = ?", String.class, UUID.fromString(prepareNoteTooLong)));

        // Unknown decision -> 404 AI_DECISION_NOT_FOUND; other workspace admin -> 403/404 (no leak).
        mockMvc.perform(post(BASE + "/ai-decisions/{decisionId}/accept", workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AI_DECISION_NOT_FOUND"));
    }

    @Test
    void concurrentAcceptAndRejectOnlyOneWinsAndAuditOnce() throws Exception {
        Workspace workspace = createWorkspace("ai-decision-race");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount adminA = createActiveUser("admina");
        createMembership(adminA, workspace, "ADMIN");
        UserAccount adminB = createActiveUser("adminb");
        createMembership(adminB, workspace, "ADMIN");
        RunSeed seed = seedRun(workspace, owner);
        callback(seed, "SUCCEEDED", "{\"summary\":\"ok\"}",
                "[{\"actionType\":\"campaign.budget.update\",\"target\":{},\"params\":{\"budget\":1},"
                        + "\"objective\":\"race\"}]")
                .andExpect(status().isOk());
        UUID decisionId = UUID.fromString(jdbc.queryForObject(
                "SELECT id::text FROM ai_decisions WHERE workspace_id = ?", String.class, workspace.getId()));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<String> accept = () -> {
            start.await();
            try {
                decisionService.accept(workspace.getId(), adminA.getId(), decisionId, null);
                return "WON";
            } catch (InvalidAiDecisionStateException exception) {
                return "CONFLICT";
            }
        };
        Callable<String> reject = () -> {
            start.await();
            try {
                decisionService.reject(workspace.getId(), adminB.getId(), decisionId, null);
                return "WON";
            } catch (InvalidAiDecisionStateException exception) {
                return "CONFLICT";
            }
        };
        Future<String> first = pool.submit(accept);
        Future<String> second = pool.submit(reject);
        start.countDown();
        List<String> outcomes = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
        pool.shutdownNow();

        assertEquals(1, outcomes.stream().filter("WON"::equals).count(),
                "exactly one of accept/reject wins under the workspace lock");
        assertEquals(1, outcomes.stream().filter("CONFLICT"::equals).count(),
                "the loser gets 409 INVALID_AI_DECISION_STATE");
        String status = jdbc.queryForObject(
                "SELECT status FROM ai_decisions WHERE id = ?", String.class, decisionId);
        assertTrue("APPROVED".equals(status) || "REJECTED".equals(status));
        assertEquals(1, auditCount(workspace.getId(), "AI_DECISION_ACCEPTED")
                        + auditCount(workspace.getId(), "AI_DECISION_REJECTED"),
                "only the winning transition is audited once");
    }

    // --------------------------------------------------------------- helpers

    private record RunSeed(UUID workspaceId, UUID userId, UUID agentId, UUID versionId, UUID taskId, UUID runId) {
    }

    private RunSeed seedRun(Workspace workspace, UserAccount requester) {
        UUID wsId = workspace.getId();
        UUID userId = requester.getId();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        UUID agentId = jdbc.queryForObject(
                "INSERT INTO agents (workspace_id, code, name, created_by) VALUES (?, ?, 'Decision Agent', ?) RETURNING id",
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
        return new RunSeed(wsId, userId, agentId, versionId, taskId, runId);
    }

    private org.springframework.test.web.servlet.ResultActions callback(
            RunSeed seed, String status, String resultJson, String proposalsJson) throws Exception {
        String body = "{\"status\":\"" + status + "\",\"result\":" + resultJson
                + ",\"usage\":[],\"steps\":[],\"proposals\":" + proposalsJson + "}";
        String path = "/internal/v1/agent-runs/" + seed.runId() + "/callback";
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
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int auditCount(UUID workspaceId, String action) {
        return count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = ?", workspaceId, action);
    }

    private int eventCount(String decisionId) {
        return count("SELECT COUNT(*) FROM ai_decision_events WHERE decision_id = ?", UUID.fromString(decisionId));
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
                Path directory = Files.createTempDirectory("affiliateos-ai-decision-jwt-");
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
