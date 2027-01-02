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
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 4.8.3 dispatch worker integration (real PostgreSQL 16, stub runtime client).
 * Covers: dispatch success, failure/backoff/exhaustion with an injected clock,
 * non-retryable 4xx fast failure, orphan-run cancel, lease protection against a
 * slow runtime call (P1-1), lease-owner finalize guard (P1-1/P2-5), control
 * events, stale dispatch event, batch size, approval expiry and stale-run
 * timeout sweepers including idempotent second ticks.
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
    private TestClock clock;
    private AiWorkerProperties properties;
    private AiWorkerService worker;

    @BeforeEach
    void setUpWorker() {
        stub = new StubRuntimeClient();
        // Microsecond precision, same as PostgreSQL timestamptz (P1-2 determinism).
        clock = new TestClock(Instant.now().truncatedTo(ChronoUnit.MICROS));
        properties = workerProperties("test-worker", 10);
        worker = buildWorker(properties, stub, clock);
    }

    private AiWorkerProperties workerProperties(String workerId, int batchSize) {
        AiWorkerProperties props = new AiWorkerProperties();
        props.setWorkerId(workerId);
        props.setBatchSize(batchSize);
        props.setMaxAttempts(2);
        props.setBackoffBase(Duration.ofSeconds(60));
        props.setBackoffCap(Duration.ofSeconds(300));
        props.setLease(Duration.ofSeconds(180));
        props.setApprovalBatchSize(20);
        props.setTimeoutBatchSize(20);
        return props;
    }

    private AiWorkerService buildWorker(AiWorkerProperties props, AgentRuntimeClient client, Clock workerClock) {
        return new AiWorkerService(
                props, client, transactionManager, workerClock,
                taskRepository, runRepository, agentVersionRepository, promptVersionRepository,
                agentVersionToolRepository, agentToolRepository, outboxRepository, approvalRepository,
                decisionRepository, auditLogService,
                new AiMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()));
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
    void dispatchFailureRequeuesWithClockBackoffThenExhaustsAndCancelsOrphans() {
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
                "SELECT status, attempts, available_at FROM agent_task_outbox WHERE id = ?", eventId);
        assertEquals("PENDING", outbox.get("status"));
        assertEquals(1, ((Number) outbox.get("attempts")).intValue());
        Instant availableAt = ((Timestamp) outbox.get("available_at")).toInstant();
        assertTrue(availableAt.isAfter(clock.instant()), "backoff must delay the retry beyond now");
        // Retryable transport failure: the possibly-started run is cancelled best-effort (orphan guard).
        assertEquals(1, stub.cancelled.size());

        // Same clock: the backoff has not elapsed -> event not claimable.
        AiWorkerService.TickResult early = worker.tick();
        assertEquals(0, early.eventsProcessed());
        assertEquals(1, jdbc.queryForList(
                "SELECT id FROM agent_runs WHERE task_id = ?", taskId).size());

        // Advance the injected clock past the backoff: second attempt runs and fails -> exhausted.
        clock.advance(Duration.ofSeconds(60));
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
        assertEquals(2, stub.cancelled.size());
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_RETRY_EXHAUSTED'", setup.workspaceId()));
        assertEquals(2, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_FAILED'", setup.workspaceId()));
    }

    @Test
    void nonRetryableClientErrorFailsFastWithoutFurtherAttempts() {
        AgentSetup setup = seedAgent();
        UUID taskId = insertTask(setup, "QUEUED", "{}", null, 300);
        UUID eventId = insertOutbox(setup.workspaceId(), taskId, null, "DISPATCH_RUN");

        stub.failNext = new AgentRuntimeClient.AgentRuntimeUnavailableException(
                "AGENT_RUNTIME_REJECTED", "400", false);
        worker.tick();

        assertEquals("FAILED", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals("AGENT_RUNTIME_REJECTED", jdbc.queryForObject(
                "SELECT failure_code FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals("DEAD", jdbc.queryForObject(
                "SELECT status FROM agent_task_outbox WHERE id = ?", String.class, eventId));
        assertEquals(0, stub.cancelled.size(), "no orphan cancel for a rejected (not started) request");
        // No retry: one run, one AGENT_TASK_FAILED audit, no AGENT_RETRY_EXHAUSTED.
        assertEquals(1, jdbc.queryForList("SELECT id FROM agent_runs WHERE task_id = ?", taskId).size());
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_FAILED'", setup.workspaceId()));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_RETRY_EXHAUSTED'", setup.workspaceId()));
    }

    @Test
    void slowRuntimeCallIsProtectedByTheLeaseAndSecondWorkerDoesNotRedispatch() throws Exception {
        AgentSetup setup = seedAgent();
        UUID taskId = insertTask(setup, "QUEUED", "{\"brief\":\"hi\"}", null, 300);
        insertOutbox(setup.workspaceId(), taskId, null, "DISPATCH_RUN");
        stub.startDelayMillis = 500;

        StubRuntimeClient otherStub = new StubRuntimeClient();
        AiWorkerProperties otherProps = workerProperties("other-worker", 10);
        AiWorkerService otherWorker = buildWorker(otherProps, otherStub, clock);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> inFlight = executor.submit(worker::processOutboxEvents);
            Thread.sleep(150);
            AiWorkerService.TickResult other = otherWorker.tick();
            assertEquals(0, other.eventsProcessed(), "claimed event must not be re-claimed before lease expiry");
            assertEquals(0, otherStub.starts.size());
            assertTrue(inFlight.get(5, TimeUnit.SECONDS) >= 1);
            assertEquals(1, stub.starts.size());
            assertEquals(0, otherStub.starts.size());
            assertEquals(1, count("SELECT COUNT(*) FROM agent_runs WHERE task_id = ?", taskId));
            assertEquals("DELIVERED", jdbc.queryForObject(
                    "SELECT status FROM agent_task_outbox WHERE task_id = ?", String.class, taskId));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void finalizeIsSkippedWhenTheLeaseOwnerChanged() {
        AgentSetup setup = seedAgent();
        UUID taskId = insertTask(setup, "QUEUED", "{}", null, 300);
        UUID eventId = insertOutbox(setup.workspaceId(), taskId, null, "DISPATCH_RUN");
        // Simulate another worker taking over the event while the start call is in flight.
        stub.onStart = () -> jdbc.update(
                "UPDATE agent_task_outbox SET claimed_by = 'other-worker' WHERE id = ?", eventId);

        worker.tick();

        assertEquals(1, stub.starts.size());
        Map<String, Object> outbox = jdbc.queryForMap(
                "SELECT status, claimed_by FROM agent_task_outbox WHERE id = ?", eventId);
        assertEquals("CLAIMED", outbox.get("status"));
        assertEquals("other-worker", outbox.get("claimed_by"));
        assertEquals("RUNNING", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_runs WHERE task_id = ?", taskId));
        // Do not leak a CLAIMED event (owner=other-worker) into later tests' claim batches.
        jdbc.update("UPDATE agent_task_outbox SET status = 'DEAD' WHERE id = ?", eventId);
    }

    @Test
    void controlEventsCallRuntimeCooperatively() {
        AgentSetup setup = seedAgent();
        UUID taskId = insertTask(setup, "RUNNING", "{}", clock.instant(), 300);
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
    void staleDispatchEventForCancelledTaskIsDroppedAndCancelReachesRuntime() {
        AgentSetup setup = seedAgent();
        UUID taskId = insertTask(setup, "CANCELLED", "{}", null, 300);
        UUID runId = insertRun(setup, taskId, 1, "CANCELLED");
        jdbc.update("UPDATE agent_tasks SET final_run_id = ?, finished_at = now() WHERE id = ?", runId, taskId);
        insertOutbox(setup.workspaceId(), taskId, null, "DISPATCH_RUN");
        insertOutbox(setup.workspaceId(), taskId, runId, "CANCEL_RUN");

        AiWorkerService.TickResult result = worker.tick();

        assertTrue(result.eventsProcessed() >= 2);
        assertEquals(0, stub.starts.size(), "a cancelled task must never be started");
        assertEquals(List.of(runId), stub.cancelled);
        assertEquals(2, count("SELECT COUNT(*) FROM agent_task_outbox WHERE task_id = ? AND status = 'DELIVERED'", taskId));
        assertEquals(1, count("SELECT COUNT(*) FROM agent_runs WHERE task_id = ?", taskId), "no new run for a dropped dispatch");
    }

    @Test
    void batchSizeLimitsEventsPerTick() {
        AgentSetup setup = seedAgent();
        UUID taskA = insertTask(setup, "QUEUED", "{\"brief\":\"a\"}", null, 300);
        UUID taskB = insertTask(setup, "QUEUED", "{\"brief\":\"b\"}", null, 300);
        insertOutbox(setup.workspaceId(), taskA, null, "DISPATCH_RUN");
        insertOutbox(setup.workspaceId(), taskB, null, "DISPATCH_RUN");
        AiWorkerProperties single = workerProperties("batch-worker", 1);
        AiWorkerService batchWorker = buildWorker(single, stub, clock);

        AiWorkerService.TickResult firstTick = batchWorker.tick();
        assertEquals(1, firstTick.eventsProcessed());
        assertEquals(1, stub.starts.size());
        AiWorkerService.TickResult secondTick = batchWorker.tick();
        assertEquals(1, secondTick.eventsProcessed());
        assertEquals(2, stub.starts.size());
    }

    @Test
    void expiresApprovalsAndTimesOutStaleRunsIdempotently() {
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

        UUID taskId = insertTask(setup, "RUNNING", "{}", clock.instant().minusSeconds(3600), 60);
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

        // Idempotent second tick: nothing is processed or audited twice.
        AiWorkerService.TickResult second = worker.tick();
        assertEquals(0, second.approvalsExpired());
        assertEquals(0, second.runsTimedOut());
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_APPROVAL_EXPIRED'", setup.workspaceId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_TIMED_OUT'", setup.workspaceId()));
    }

    @Test
    void claimBoundaryIsInclusiveForPendingEvents() {
        AgentSetup setup = seedAgent();
        UUID taskDue = insertTask(setup, "QUEUED", "{}", null, 300);
        insertOutboxAt(setup.workspaceId(), taskDue, null, "DISPATCH_RUN", clock.instant());
        // 1 microsecond later is not yet claimable at this clock instant.
        UUID taskEarly = insertTask(setup, "QUEUED", "{}", null, 300);
        insertOutboxAt(setup.workspaceId(), taskEarly, null, "DISPATCH_RUN",
                clock.instant().plus(1, ChronoUnit.MICROS));

        worker.tick();

        assertEquals(1, stub.starts.size());
        assertEquals(taskDue, stub.starts.getFirst().taskId());
        assertEquals("DELIVERED", jdbc.queryForObject(
                "SELECT status FROM agent_task_outbox WHERE task_id = ?", String.class, taskDue));
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT status FROM agent_task_outbox WHERE task_id = ?", String.class, taskEarly));
        assertEquals("QUEUED", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskEarly));
        // Do not leak a claimable PENDING event into the next test's global claim batch.
        jdbc.update("UPDATE agent_task_outbox SET status = 'DEAD' WHERE task_id = ?", taskEarly);
    }

    @Test
    void expiredLeaseIsReclaimableAtBoundaryButLiveLeaseIsNot() {
        AgentSetup setup = seedAgent();
        // Crashed worker left a CLAIMED event whose lease expires exactly at the clock instant.
        UUID taskExpired = insertTask(setup, "QUEUED", "{}", null, 300);
        UUID eventExpired = insertOutboxAt(setup.workspaceId(), taskExpired, null, "DISPATCH_RUN", clock.instant());
        claimRow(eventExpired, "crashed-worker", clock.instant(), clock.instant());

        // Same, but the lease is still live for another microsecond.
        UUID taskLive = insertTask(setup, "QUEUED", "{}", null, 300);
        UUID eventLive = insertOutboxAt(setup.workspaceId(), taskLive, null, "DISPATCH_RUN", clock.instant());
        claimRow(eventLive, "crashed-worker", clock.instant(), clock.instant().plus(1, ChronoUnit.MICROS));

        worker.tick();

        assertEquals(1, stub.starts.size());
        assertEquals(taskExpired, stub.starts.getFirst().taskId());
        assertEquals("DELIVERED", jdbc.queryForObject(
                "SELECT status FROM agent_task_outbox WHERE id = ?", String.class, eventExpired));
        assertEquals(2, count("SELECT attempts FROM agent_task_outbox WHERE id = ?", eventExpired));
        Map<String, Object> live = jdbc.queryForMap(
                "SELECT status, claimed_by FROM agent_task_outbox WHERE id = ?", eventLive);
        assertEquals("CLAIMED", live.get("status"));
        assertEquals("crashed-worker", live.get("claimed_by"));
        assertEquals("QUEUED", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskLive));
        // Do not leak a (soon-expiring) claimed event into the next test's global claim batch.
        jdbc.update("UPDATE agent_task_outbox SET status = 'DEAD' WHERE id = ?", eventLive);
    }

    @Test
    void sweeperBoundariesAreInclusiveAtExactEquality() {
        AgentSetup setup = seedAgent();
        // expires_at == now: expired (inclusive).
        UUID approvalId = jdbc.queryForObject("""
                INSERT INTO agent_approvals
                    (workspace_id, action_request_id, action_type, operation_class, actor_user_id,
                     target_resource_type, payload, payload_digest, payload_schema_version, policy_version,
                     risk_level, expires_at)
                VALUES (?, 'req-eq', 'campaign.budget.update', 'FINANCIAL_ACTION', ?, 'CAMPAIGN',
                        '{}'::jsonb, ?, 'v1', 'v1', 'HIGH', ?)
                RETURNING id
                """, UUID.class, setup.workspaceId(), setup.userId(), SHA,
                OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        // started_at + timeout_seconds == now: timed out (inclusive).
        UUID taskId = insertTask(setup, "RUNNING", "{}", clock.instant().minusSeconds(60), 60);
        UUID runId = insertRun(setup, taskId, 1, "RUNNING");
        jdbc.update("UPDATE agent_tasks SET final_run_id = ? WHERE id = ?", runId, taskId);

        AiWorkerService.TickResult result = worker.tick();

        assertTrue(result.approvalsExpired() >= 1);
        assertEquals("EXPIRED", jdbc.queryForObject(
                "SELECT status FROM agent_approvals WHERE id = ?", String.class, approvalId));
        assertTrue(result.runsTimedOut() >= 1);
        assertEquals("TIMED_OUT", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals("TIMED_OUT", jdbc.queryForObject(
                "SELECT status FROM agent_runs WHERE id = ?", String.class, runId));
    }

    @Test
    void exhaustedClaimIsSweptToDeadAndTaskFailed() {
        AgentSetup setup = seedAgent();
        UUID taskId = insertTask(setup, "RUNNING", "{}", clock.instant(), 300);
        UUID runId = insertRun(setup, taskId, 1, "RUNNING");
        jdbc.update("UPDATE agent_tasks SET final_run_id = ? WHERE id = ?", runId, taskId);
        UUID eventId = insertOutboxAt(setup.workspaceId(), taskId, runId, "DISPATCH_RUN", clock.instant());
        claimRow(eventId, "crashed-worker", clock.instant(), clock.instant());
        jdbc.update("UPDATE agent_task_outbox SET attempts = max_attempts WHERE id = ?", eventId);

        AiWorkerService.TickResult first = worker.tick();

        assertTrue(first.staleClaimsRecovered() >= 1);
        Map<String, Object> outbox = jdbc.queryForMap(
                "SELECT status, last_error, claimed_by FROM agent_task_outbox WHERE id = ?", eventId);
        assertEquals("DEAD", outbox.get("status"));
        assertEquals("AGENT_RETRY_EXHAUSTED", outbox.get("last_error"));
        assertEquals("FAILED", jdbc.queryForObject(
                "SELECT status FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals("AGENT_RETRY_EXHAUSTED", jdbc.queryForObject(
                "SELECT failure_code FROM agent_tasks WHERE id = ?", String.class, taskId));
        assertEquals("FAILED", jdbc.queryForObject(
                "SELECT status FROM agent_runs WHERE id = ?", String.class, runId));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_RETRY_EXHAUSTED'", setup.workspaceId()));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_TASK_FAILED'", setup.workspaceId()));

        AiWorkerService.TickResult second = worker.tick();
        assertEquals(0, second.staleClaimsRecovered());
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'AGENT_RETRY_EXHAUSTED'", setup.workspaceId()));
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
        return insertOutboxAt(workspaceId, taskId, runId, eventType, clock.instant());
    }

    /** Insert PENDING outbox with an explicit available_at (microsecond-exact, test clock). */
    private UUID insertOutboxAt(
            UUID workspaceId, UUID taskId, UUID runId, String eventType, Instant availableAt) {
        return jdbc.queryForObject("""
                INSERT INTO agent_task_outbox
                    (workspace_id, task_id, run_id, event_type, dedupe_key, available_at)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """, UUID.class, workspaceId, taskId, runId, eventType, hex64(),
                OffsetDateTime.ofInstant(availableAt, ZoneOffset.UTC));
    }

    /** Simulate another worker's claim row with a specific lease expiry. */
    private void claimRow(UUID eventId, String workerId, Instant claimedAt, Instant leaseExpiresAt) {
        jdbc.update("""
                UPDATE agent_task_outbox
                SET status = 'CLAIMED', claimed_by = ?, claimed_at = ?, lease_expires_at = ?, attempts = 1
                WHERE id = ?
                """, workerId, OffsetDateTime.ofInstant(claimedAt, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(leaseExpiresAt, ZoneOffset.UTC), eventId);
    }

    private String hex64() {
        return (UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "")).substring(0, 64);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    /** Mutable clock so backoff / timeout / expiry boundaries are testable. */
    private static final class TestClock extends Clock {

        private Instant now;

        TestClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** Stub runtime: records calls; can fail, delay, or run a hook while the start call is in flight. */
    private static final class StubRuntimeClient implements AgentRuntimeClient {

        private final List<RunStartCommand> starts = new CopyOnWriteArrayList<>();
        private final List<UUID> cancelled = new CopyOnWriteArrayList<>();
        private final List<UUID> paused = new CopyOnWriteArrayList<>();
        private final List<UUID> resumed = new CopyOnWriteArrayList<>();
        private volatile RuntimeException failNext;
        private volatile long startDelayMillis;
        private volatile Runnable onStart;

        @Override
        public void startRun(RunStartCommand command) {
            if (startDelayMillis > 0) {
                try {
                    Thread.sleep(startDelayMillis);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
            Runnable hook = onStart;
            if (hook != null) {
                onStart = null;
                hook.run();
            }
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
