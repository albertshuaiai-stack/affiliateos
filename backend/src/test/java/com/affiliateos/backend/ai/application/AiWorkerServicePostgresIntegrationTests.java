package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskOutboxRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskRepository;
import com.affiliateos.backend.ai.infrastructure.AgentToolRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionToolRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionRepository;
import com.affiliateos.backend.ai.infrastructure.PromptVersionRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.platform.security.JwtTokenConstants;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 4.8.3 dispatch worker integration (real PostgreSQL 16, stub runtime client):
 * outbox claim/lease -> task RUNNING + run attempt -> runtime start; failure
 * requeue/backoff/exhaustion; cooperative control events; approval expiry and
 * stale-run timeout sweepers. No real Python / model call happens here.
 */
@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class AiWorkerServicePostgresIntegrationTests {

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
    private JdbcTemplate jdbc;
    @Autowired
    private AgentTaskRepository taskRepository;
    @Autowired
    private AgentRunRepository runRepository;
    @Autowired
    private AgentVersionRepository agentVersionRepository;
    @Autowired
    private PromptVersionRepository promptVersionRepository;
    @Autowired
    private AgentVersionToolRepository agentVersionToolRepository;
    @Autowired
    private AgentToolRepository agentToolRepository;
    @Autowired
    private AgentTaskOutboxRepository outboxRepository;
    @Autowired
    private AgentApprovalRepository approvalRepository;
    @Autowired
    private AiDecisionRepository decisionRepository;
    @Autowired
    private AuditLogService auditLogService;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private StubRuntimeClient stub;
    private AiWorkerService worker;

    @BeforeEach
    void setUpWorker() {
        stub = new StubRuntimeClient();
        AiWorkerProperties properties = new AiWorkerProperties();
        properties.setWorkerId("test-worker");
        properties.setBatchSize(10);
        properties.setMaxAttempts(2);
        properties.setBackoffBase(Duration.ZERO);
        properties.setBackoffCap(Duration.ZERO);
        properties.setLease(Duration.ofSeconds(30));
        properties.setApprovalBatchSize(20);
        properties.setTimeoutBatchSize(20);
        worker = new AiWorkerService(
                properties, stub, transactionManager, Clock.systemUTC(),
                taskRepository, runRepository, agentVersionRepository, promptVersionRepository,
                agentVersionToolRepository, agentToolRepository, outboxRepository, approvalRepository,
                decisionRepository, auditLogService);
    }

    @Test
    void dispatchesQueuedTaskCreatesRunAndDeliversOutbox() {
        AgentSetup setup = seedAgent();
        UUID taskId = insertTask(setup, "QUEUED", "{\"brief\":\"hi\"}", null, 300);
        UUID eventId = insertOutbox(setup.workspaceId(), taskId, null, "DISPATCH_RUN");

        AiWorkerService.TickResult result = worker.tick();

        assertTrue(result.eventsProcessed() >= 1);
        assertEquals(1, stub.starts.size());
        AgentRuntimeClient.RunStartCommand command = stub.starts.getFirst();
        assertEquals(taskId, command.taskId());
        assertEquals(setup.versionId(), command.agentVersionId());
        assertEquals("gpt-test", command.model());
        assertEquals("Summarize hi", command.promptText());
        assertEquals(1, command.tools().size());
        assertEquals("analytics.get_overview", command.tools().getFirst().code());
        assertEquals("READ", command.tools().getFirst().operationClass());
        assertEquals(300, command.timeoutSeconds());
        UUID runId = command.runId();

        assertEquals("RUNNING", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals(runId, jdbc.queryForObject(
                "SELECT final_run_id FROM agent_tasks WHERE id = ?", UUID.class, taskId));
        Map<String, Object> run = jdbc.queryForMap(
                "SELECT attempt, status, model FROM agent_runs WHERE id = ?", runId);
        assertEquals(1, ((Number) run.get("attempt")).intValue());
        assertEquals("RUNNING", run.get("status"));
        Map<String, Object> outbox = jdbc.queryForMap(
                "SELECT status, attempts FROM agent_task_outbox WHERE id = ?", eventId);
        assertEquals("DELIVERED", outbox.get("status"));
        assertEquals(1, ((Number) outbox.get("attempts")).intValue());
    }

    @Test
    void dispatchFailureRequeuesWithBackoffThenExhausts() {
        AgentSetup setup = seedAgent();
        UUID taskId = insertTask(setup, "QUEUED", "{\"brief\":\"hi\"}", null, 300);
        UUID eventId = insertOutbox(setup.workspaceId(), taskId, null, "DISPATCH_RUN");

        stub.failNext = new AgentRuntimeClient.AgentRuntimeUnavailableException("AGENT_RUNTIME_TIMEOUT", "timeout");
        worker.tick();

        assertEquals(0, stub.starts.size());
        assertEquals("QUEUED", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskId));
        List<Map<String, Object>> runs = jdbc.queryForList(
                "SELECT attempt, status, error_code FROM agent_runs WHERE task_id = ? ORDER BY attempt", taskId);
        assertEquals(1, runs.size());
        assertEquals("FAILED", runs.get(0).get("status"));
        assertEquals("AGENT_RUNTIME_TIMEOUT", runs.get(0).get("error_code"));
        Map<String, Object> outbox = jdbc.queryForMap(
                "SELECT status, attempts FROM agent_task_outbox WHERE id = ?", eventId);
        assertEquals("PENDING", outbox.get("status"));
        assertEquals(1, ((Number) outbox.get("attempts")).intValue());

        stub.failNext = new AgentRuntimeClient.AgentRuntimeUnavailableException("AGENT_RUNTIME_TIMEOUT", "timeout");
        worker.tick();

        runs = jdbc.queryForList(
                "SELECT attempt, status, error_code FROM agent_runs WHERE task_id = ? ORDER BY attempt", taskId);
        assertEquals(2, runs.size());
        assertEquals("FAILED", runs.get(1).get("status"));
        assertEquals("FAILED", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals("AGENT_RETRY_EXHAUSTED", jdbc.queryForObject(
                "SELECT failure_code FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals("DEAD", jdbc.queryForObject(
                "SELECT status FROM agent_task_outbox WHERE id = ?", String.class, eventId));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_RETRY_EXHAUSTED'", setup.workspaceId()));
        assertEquals(2, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_FAILED'", setup.workspaceId()));
    }

    @Test
    void controlEventsCallRuntimeCooperatively() {
        AgentSetup setup = seedAgent();
        UUID taskId = insertTask(setup, "RUNNING", "{}", Instant.now(), 300);
        UUID runId = insertRun(setup, taskId, 1, "RUNNING");
        jdbc.update("UPDATE agent_tasks SET final_run_id = ? WHERE id = ?", runId, taskId);
        insertOutbox(setup.workspaceId(), taskId, runId, "PAUSE_RUN");
        insertOutbox(setup.workspaceId(), taskId, runId, "RESUME_RUN");
        insertOutbox(setup.workspaceId(), taskId, runId, "CANCEL_RUN");

        AiWorkerService.TickResult result = worker.tick();

        assertTrue(result.eventsProcessed() >= 3);
        assertEquals(List.of(runId), stub.paused);
        assertEquals(List.of(runId), stub.resumed);
        assertEquals(List.of(runId), stub.cancelled);
        assertEquals(0, count("SELECT COUNT(*) FROM agent_task_outbox WHERE task_id = ? AND status <> 'DELIVERED'", taskId));
    }

    @Test
    void expiresApprovalsAndTimesOutStaleRuns() {
        AgentSetup setup = seedAgent();

        UUID approvalId = jdbc.queryForObject("""
                INSERT INTO agent_approvals
                    (workspace_id, action_request_id, action_type, operation_class, actor_user_id,
                     target_resource_type, payload, payload_digest, payload_schema_version, policy_version,
                     risk_level, expires_at)
                VALUES (?, 'req-1', 'campaign.budget.update', 'FINANCIAL_ACTION', ?, 'CAMPAIGN',
                        '{}'::jsonb, ?, 'v1', 'v1', 'HIGH', now() - interval '1 minute')
                RETURNING id
                """, UUID.class, setup.workspaceId(), setup.userId(), SHA);
        UUID decisionId = jdbc.queryForObject("""
                INSERT INTO ai_decisions
                    (workspace_id, origin, objective, input_snapshot, proposed_action, risk_level,
                     operation_class, approval_requirement, approval_status, approval_id, status,
                     action_payload_digest, policy_version, actor_user_id, dedupe_key, created_by)
                VALUES (?, 'HUMAN', 'Objective', '{}'::jsonb, '{}'::jsonb, 'HIGH', 'FINANCIAL_ACTION',
                        'REQUIRED', 'PENDING', ?, 'PENDING_APPROVAL', ?, 'v1', ?, ?, ?)
                RETURNING id
                """, UUID.class, setup.workspaceId(), approvalId, SHA, setup.userId(), hex64(), setup.userId());
        jdbc.update("UPDATE agent_approvals SET decision_id = ? WHERE id = ?", decisionId, approvalId);

        UUID taskId = insertTask(setup, "RUNNING", "{}", Instant.now().minusSeconds(3600), 60);
        UUID runId = insertRun(setup, taskId, 1, "RUNNING");
        jdbc.update("UPDATE agent_tasks SET final_run_id = ? WHERE id = ?", runId, taskId);

        AiWorkerService.TickResult result = worker.tick();

        assertTrue(result.approvalsExpired() >= 1);
        assertEquals("EXPIRED", jdbc.queryForObject(
                "SELECT status FROM agent_approvals WHERE id = ?", String.class, approvalId));
        assertEquals("EXPIRED", jdbc.queryForObject(
                "SELECT status FROM ai_decisions WHERE id = ?", String.class, decisionId));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_APPROVAL_EXPIRED'", setup.workspaceId()));

        assertTrue(result.runsTimedOut() >= 1);
        assertEquals("TIMED_OUT", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals("TIMEOUT", jdbc.queryForObject(
                "SELECT failure_code FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals("TIMED_OUT", jdbc.queryForObject(
                "SELECT status FROM agent_runs WHERE id = ?", String.class, runId));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_TIMED_OUT'", setup.workspaceId()));
        assertTrue(stub.cancelled.contains(runId));
        assertFalse(stub.starts.contains(runId));
    }

    // ---------------------------------------------------------------- fixtures

    private record AgentSetup(UUID workspaceId, UUID userId, UUID agentId, UUID versionId) {
    }

    private AgentSetup seedAgent() {
        UUID workspaceId = insertWorkspace();
        UUID userId = insertUser();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        UUID agentId = jdbc.queryForObject(
                "INSERT INTO agents (workspace_id, code, name, created_by) VALUES (?, ?, 'AI Agent', ?) RETURNING id",
                UUID.class, workspaceId, "agent_" + suffix, userId);
        UUID promptId = jdbc.queryForObject("""
                INSERT INTO prompt_versions
                    (workspace_id, code, version, name, content, variables, content_hash, status, created_by, published_at)
                VALUES (?, ?, 1, 'Prompt', 'Summarize {{brief}}',
                        '[{"name":"brief","required":true,"type":"string"}]'::jsonb, ?, 'PUBLISHED', ?, now())
                RETURNING id
                """, UUID.class, workspaceId, "prompt_" + suffix, SHA, userId);
        UUID versionId = jdbc.queryForObject("""
                INSERT INTO agent_versions
                    (workspace_id, agent_id, version, status, prompt_version_id, model, model_params,
                     input_schema, output_schema, timeout_seconds, max_tokens, max_cost, created_by, published_at)
                VALUES (?, ?, 1, 'PUBLISHED', ?, 'gpt-test', '{}'::jsonb, '{"type":"object"}'::jsonb,
                        '{"type":"object"}'::jsonb, 300, 1000, 0.5, ?, now())
                RETURNING id
                """, UUID.class, workspaceId, agentId, promptId, userId);
        jdbc.update("""
                INSERT INTO agent_version_tools (agent_version_id, tool_id, workspace_id)
                SELECT ?, id, ? FROM agent_tools WHERE code = 'analytics.get_overview'
                """, versionId, workspaceId);
        return new AgentSetup(workspaceId, userId, agentId, versionId);
    }

    private UUID insertWorkspace() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        return jdbc.queryForObject(
                "INSERT INTO workspaces (id, name, slug) VALUES (?, 'AI Worker WS', ?) RETURNING id",
                UUID.class, UUID.randomUUID(), "aiw" + suffix);
    }

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, display_name, password_hash, email_verified_at) "
                + "VALUES (?, ?, 'AI Worker User', 'hash', now())", id, "aiw-" + id + "@example.test");
        return id;
    }

    private UUID insertTask(AgentSetup setup, String status, String inputJson, Instant startedAt, int timeoutSeconds) {
        return jdbc.queryForObject("""
                INSERT INTO agent_tasks
                    (workspace_id, agent_id, agent_version_id, input, context, input_hash, status,
                     requested_by, timeout_seconds, max_tokens, max_cost, started_at)
                VALUES (?, ?, ?, ?::jsonb, '{}'::jsonb, ?, ?, ?, ?, 1000, 0.5, ?)
                RETURNING id
                """, UUID.class, setup.workspaceId(), setup.agentId(), setup.versionId(), inputJson, SHA,
                status, setup.userId(), timeoutSeconds, startedAt == null ? null : Timestamp.from(startedAt));
    }

    private UUID insertRun(AgentSetup setup, UUID taskId, int attempt, String status) {
        return jdbc.queryForObject("""
                INSERT INTO agent_runs
                    (workspace_id, task_id, attempt, status, agent_version_id, prompt_version_id, model,
                     cost_currency, started_at)
                VALUES (?, ?, ?, ?, ?, ?, 'gpt-test', 'USD', now())
                RETURNING id
                """, UUID.class, setup.workspaceId(), taskId, attempt, status, setup.versionId(), promptIdOf(setup));
    }

    private UUID promptIdOf(AgentSetup setup) {
        return jdbc.queryForObject(
                "SELECT prompt_version_id FROM agent_versions WHERE id = ?", UUID.class, setup.versionId());
    }

    private UUID insertOutbox(UUID workspaceId, UUID taskId, UUID runId, String eventType) {
        return jdbc.queryForObject("""
                INSERT INTO agent_task_outbox (workspace_id, task_id, run_id, event_type, dedupe_key)
                VALUES (?, ?, ?, ?, ?)
                RETURNING id
                """, UUID.class, workspaceId, taskId, runId, eventType, hex64());
    }

    private String hex64() {
        return (UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "")).substring(0, 64);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    /** Stub runtime: records calls; fails startRun when failNext is set. */
    private static final class StubRuntimeClient implements AgentRuntimeClient {

        private final List<RunStartCommand> starts = new CopyOnWriteArrayList<>();
        private final List<UUID> cancelled = new CopyOnWriteArrayList<>();
        private final List<UUID> paused = new CopyOnWriteArrayList<>();
        private final List<UUID> resumed = new CopyOnWriteArrayList<>();
        private volatile RuntimeException failNext;

        @Override
        public void startRun(RunStartCommand command) {
            RuntimeException failure = failNext;
            if (failure != null) {
                failNext = null;
                throw failure;
            }
            starts.add(command);
        }

        @Override
        public void cancelRun(UUID runId) {
            cancelled.add(runId);
        }

        @Override
        public void pauseRun(UUID runId) {
            paused.add(runId);
        }

        @Override
        public void resumeRun(UUID runId) {
            resumed.add(runId);
        }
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
                Path directory = Files.createTempDirectory("affiliateos-ai-worker-jwt-");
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
