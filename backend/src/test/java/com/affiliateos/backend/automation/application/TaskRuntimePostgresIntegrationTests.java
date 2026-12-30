package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.TaskContext;
import com.affiliateos.backend.automation.api.TaskDescriptor;
import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.api.TaskResult;
import com.affiliateos.backend.automation.application.runtime.WorkItem;
import com.affiliateos.backend.automation.application.runtime.WorkerRuntime;
import com.affiliateos.backend.automation.domain.ScheduledJob;
import com.affiliateos.backend.automation.domain.ScheduledJobStatus;
import com.affiliateos.backend.automation.domain.TaskRun;
import com.affiliateos.backend.automation.domain.TaskRunStatus;
import com.affiliateos.backend.automation.domain.TaskTrigger;
import com.affiliateos.backend.automation.infrastructure.ScheduledJobRepository;
import com.affiliateos.backend.automation.infrastructure.TaskRunRepository;
import com.affiliateos.backend.automation.support.MutableClock;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.automation.worker.jitter-ratio=0",
        "affiliateos.automation.worker.lease=PT1S",
        "affiliateos.automation.worker.batch-size=20",
        "affiliateos.automation.worker.task-backoff-base=PT5S",
        "affiliateos.automation.worker.task-backoff-cap=PT300S",
        "affiliateos.automation.worker.misfire-grace=PT60S"
})
@Testcontainers
class TaskRuntimePostgresIntegrationTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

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

    @TestConfiguration
    static class HandlerConfiguration {
        @Bean
        TaskHandler commissionSyncHandler() {
            return new SuccessHandler("commission.sync_conversions", 3, 900, "count", 2);
        }

        @Bean
        TaskHandler metricRefreshHandler() {
            return new SuccessHandler("analytics.metric_refresh", 3, 900, "refreshed", 5);
        }

        @Bean
        TaskHandler successHandler() {
            return new SuccessHandler("test.success", 3, 30, "count", 1);
        }

        @Bean
        TaskHandler skipHandler() {
            return new SkipHandler();
        }

        @Bean
        TaskHandler flakyHandler() {
            return new FlakyHandler();
        }

        @Bean
        TaskHandler alwaysFailHandler() {
            return new AlwaysFailHandler();
        }

        @Bean
        TaskHandler invalidHandler() {
            return new ValidationFailureHandler();
        }

        @Bean
        TaskHandler dataIntegrityHandler() {
            return new DataIntegrityFailureHandler();
        }

        @Bean
        TaskHandler unexpectedHandler() {
            return new UnexpectedExceptionHandler();
        }

        @Bean
        TaskHandler timeoutHandler() {
            return new TimeoutHandler();
        }

        @Bean
        TaskHandler bigOutputHandler() {
            return new BigOutputHandler();
        }

        @Bean
        TaskHandler nonRetryableHandler() {
            return new NonRetryableHandler();
        }

        @Bean
        TaskHandler slowHandler() {
            return new SlowHandler();
        }
        @Bean
        TaskHandler skipBigHandler() {
            return new SkipBigHandler();
        }

    }

    abstract static class BaseHandler implements TaskHandler {
        private final String taskType;
        private final int maxAttempts;
        private final int timeoutSeconds;

        BaseHandler(String taskType, int maxAttempts, int timeoutSeconds) {
            this.taskType = taskType;
            this.maxAttempts = maxAttempts;
            this.timeoutSeconds = timeoutSeconds;
        }

        @Override
        public TaskDescriptor descriptor() {
            return new TaskDescriptor(taskType, "Test handler " + taskType, true, maxAttempts,
                    Duration.ofSeconds(timeoutSeconds));
        }
    }

    static class SuccessHandler extends BaseHandler {
        private final String field;
        private final int value;

        SuccessHandler(String taskType, int maxAttempts, int timeoutSeconds, String field, int value) {
            super(taskType, maxAttempts, timeoutSeconds);
            this.field = field;
            this.value = value;
        }

        @Override
        public TaskResult execute(TaskContext context) {
            ObjectNode output = JSON.createObjectNode();
            output.put(field, value);
            output.put("attempt", context.attempt());
            return TaskResult.success(output);
        }
    }

    static class SkipHandler extends BaseHandler {
        SkipHandler() {
            super("test.skip", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            ObjectNode output = JSON.createObjectNode();
            output.put("reason", "no work");
            return TaskResult.skipped(output);
        }
    }

    static class FlakyHandler extends BaseHandler {
        static final AtomicInteger FAILURES_REMAINING = new AtomicInteger(0);
        static final AtomicInteger CALLS = new AtomicInteger(0);

        FlakyHandler() {
            super("test.flaky", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            CALLS.incrementAndGet();
            if (FAILURES_REMAINING.getAndUpdate(value -> value > 0 ? value - 1 : 0) > 0) {
                return TaskResult.failure("PROVIDER_ERROR", true, "provider temporarily unavailable");
            }
            return TaskResult.success(JSON.createObjectNode().put("ok", true));
        }
    }

    static class AlwaysFailHandler extends BaseHandler {
        AlwaysFailHandler() {
            super("test.always_fail", 2, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            return TaskResult.failure("PROVIDER_ERROR", true, "provider unavailable");
        }
    }

    static class ValidationFailureHandler extends BaseHandler {
        ValidationFailureHandler() {
            super("test.invalid", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            return TaskResult.failure("VALIDATION_ERROR", true, "input is invalid");
        }
    }

    static class DataIntegrityFailureHandler extends BaseHandler {
        DataIntegrityFailureHandler() {
            super("test.data_integrity", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            return TaskResult.failure("DATA_INTEGRITY_ERROR", true, "ledger mismatch");
        }
    }

    static class UnexpectedExceptionHandler extends BaseHandler {
        UnexpectedExceptionHandler() {
            super("test.unexpected", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            throw new IllegalStateException("boom with sensitive detail");
        }
    }

    static class TimeoutHandler extends BaseHandler {
        static volatile MutableClock clock;

        TimeoutHandler() {
            super("test.timeout", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            clock.advance(Duration.ofSeconds(40));
            return TaskResult.success(JSON.createObjectNode().put("late", true));
        }
    }

    static class BigOutputHandler extends BaseHandler {
        BigOutputHandler() {
            super("test.big_output", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            return TaskResult.success(JSON.createObjectNode().put("blob", "x".repeat(3000)));
        }
    }

    static class NonRetryableHandler extends BaseHandler {
        NonRetryableHandler() {
            super("test.non_retryable", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            return TaskResult.failure("PERMANENT_FAILURE", false, "object was deleted");
        }
    }

    static class SlowHandler extends BaseHandler {
        static final AtomicInteger CALLS = new AtomicInteger(0);

        SlowHandler() {
            super("test.slow", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            CALLS.incrementAndGet();
            try {
                Thread.sleep(150);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            return TaskResult.success(JSON.createObjectNode().put("slow", true));
        }
    }


    static class SkipBigHandler extends BaseHandler {
        SkipBigHandler() {
            super("test.skip_big", 3, 30);
        }

        @Override
        public TaskResult execute(TaskContext context) {
            ObjectNode output = JSON.createObjectNode();
            output.put("blob", "x".repeat(3000));
            return TaskResult.skipped(output);
        }
    }

    @Autowired
    private TaskRunRepository taskRunRepository;

    @Autowired
    private ScheduledJobRepository scheduledJobRepository;

    @Autowired
    private TaskQueueAdapter taskQueueAdapter;

    @Autowired
    private TaskHandlerRegistry taskHandlerRegistry;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private AutomationWorkerProperties properties;

    @Autowired
    private ScheduledJobMaterializer materializer;

    @Autowired
    private ScheduledJobCatalogService catalogService;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private MutableClock clock;
    private Workspace workspace;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.now().plusSeconds(2).truncatedTo(ChronoUnit.MILLIS));
        TimeoutHandler.clock = clock;
        FlakyHandler.FAILURES_REMAINING.set(0);
        FlakyHandler.CALLS.set(0);
        SlowHandler.CALLS.set(0);
        jdbcTemplate.update("DELETE FROM task_runs");
        jdbcTemplate.update("DELETE FROM scheduled_jobs");
        workspace = workspaceRepository.saveAndFlush(
                new Workspace("Tasks " + UUID.randomUUID(), "tasks-" + UUID.randomUUID()));
    }

    @AfterEach
    void tearDown() {
        FlakyHandler.FAILURES_REMAINING.set(0);
    }

    private WorkerRuntime runtime(String workerId) {
        TaskWorkProcessor processor = new TaskWorkProcessor(taskHandlerRegistry, jsonMapper, clock);
        return new WorkerRuntime(workerId, taskQueueAdapter, processor, properties, clock);
    }

    private TaskRun createRun(String taskType, int maxAttempts) {
        return taskRunRepository.saveAndFlush(TaskRun.createScheduled(
                workspace.getId(), null, taskType, TaskTrigger.MANUAL, maxAttempts,
                "manual:" + UUID.randomUUID(), Instant.now()));
    }

    @Test
    void catalogRegistersSystemJobsIdempotentlyAndMaterializerRunsThem() {
        // catalog now has 3 system jobs: commission sync, analytics metric refresh and (4.6) tracking reconciliation
        assertEquals(3, catalogService.ensureJobsForWorkspace(workspace.getId()));
        assertEquals(0, catalogService.ensureJobsForWorkspace(workspace.getId()));

        ScheduledJob commissionJob = scheduledJobRepository
                .findByWorkspaceIdAndTaskKey(workspace.getId(), "sys.commission.sync_conversions").orElseThrow();
        assertEquals("commission.sync_conversions", commissionJob.getTaskType());
        assertEquals("0 0 * * * *", commissionJob.getCronExpression());
        assertEquals("UTC", commissionJob.getTimezone());
        assertEquals(ScheduledJobStatus.ACTIVE, commissionJob.getStatus());
        assertNotNull(commissionJob.getNextRunAt());

        Instant scheduledAt = Instant.now().minusSeconds(5);
        commissionJob.advanceNextRun(scheduledAt);
        scheduledJobRepository.saveAndFlush(commissionJob);

        ScheduledJobMaterializer.MaterializeResult first = materializer.materializeOnce();
        assertTrue(first.runsCreated() >= 1);
        TaskRun run = taskRunRepository.findByWorkspaceIdAndIdempotencyKey(
                workspace.getId(), commissionJob.getId() + ":" + scheduledAt.getEpochSecond()).orElseThrow();
        assertEquals("commission.sync_conversions", run.getTaskType());
        assertEquals(TaskTrigger.SCHEDULE, run.getTrigger());
        assertEquals(TaskRunStatus.PENDING, run.getStatus());
        assertEquals(3, run.getMaxAttempts());
        assertEquals(commissionJob.getId(), run.getScheduledJobId());
        commissionJob = scheduledJobRepository.findById(commissionJob.getId()).orElseThrow();
        assertTrue(commissionJob.getNextRunAt().isAfter(Instant.now().minusSeconds(1)));

        ScheduledJobMaterializer.MaterializeResult second = materializer.materializeOnce();
        assertEquals(0, second.runsCreated());

        WorkerRuntime runtime = runtime("task-catalog");
        WorkerRuntime.TickResult tick = runtime.tick();
        assertEquals(1, tick.succeeded());
        run = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(TaskRunStatus.SUCCEEDED, run.getStatus());
        assertEquals(1, run.getAttempts());
        assertEquals(2, ((Number) run.getOutputSummary().get("count")).intValue());
        assertEquals(1, ((Number) run.getOutputSummary().get("attempt")).intValue());
        commissionJob = scheduledJobRepository.findById(commissionJob.getId()).orElseThrow();
        assertEquals("SUCCEEDED", commissionJob.getLastStatus());
        assertNotNull(commissionJob.getLastRunAt());

        ScheduledJob metricJob = scheduledJobRepository
                .findByWorkspaceIdAndTaskKey(workspace.getId(), "sys.analytics.metric_refresh").orElseThrow();
        metricJob.advanceNextRun(Instant.now().minusSeconds(5));
        scheduledJobRepository.saveAndFlush(metricJob);
        assertTrue(materializer.materializeOnce().runsCreated() >= 1);
        WorkerRuntime.TickResult metricTick = runtime.tick();
        // the catalog now also contains the 4.6 tracking reconciliation job, so an extra due run may
        // be processed in the same tick; the metric job itself must still succeed and nothing may fail.
        assertEquals(0, metricTick.retried());
        assertEquals(0, metricTick.dead());
        assertTrue(metricTick.succeeded() >= 1);
        metricJob = scheduledJobRepository.findById(metricJob.getId()).orElseThrow();
        assertEquals("SUCCEEDED", metricJob.getLastStatus());
    }

    @Test
    void oneOffJobRunsOnceAndCompletes() {
        ScheduledJob job = scheduledJobRepository.saveAndFlush(ScheduledJob.createOneOff(
                workspace.getId(), "sys.one_off.test", "test.success", Map.of(),
                Instant.now().minusSeconds(5), null));

        assertEquals(1, materializer.materializeOnce().runsCreated());
        TaskRun run = taskRunRepository
                .findByWorkspaceIdAndIdempotencyKey(workspace.getId(), job.getId() + ":once").orElseThrow();
        assertEquals(TaskRunStatus.PENDING, run.getStatus());
        job = scheduledJobRepository.findById(job.getId()).orElseThrow();
        assertEquals(ScheduledJobStatus.COMPLETED, job.getStatus());
        assertNull(job.getNextRunAt());
        assertEquals("PENDING", job.getLastStatus());

        assertEquals(0, materializer.materializeOnce().runsCreated());
        WorkerRuntime runtime = runtime("task-one-off");
        assertEquals(1, runtime.tick().succeeded());
        assertEquals(TaskRunStatus.SUCCEEDED, taskRunRepository.findById(run.getId()).orElseThrow().getStatus());
    }


    @Test
    void skippedBigOutputKeepsSkippedFlag() {
        TaskRun run = createRun("test.skip_big", 3);
        assertEquals(1, runtime("task-skip-big").tick().succeeded());
        Map<String, Object> output = taskRunRepository.findById(run.getId()).orElseThrow().getOutputSummary();
        assertEquals(Boolean.TRUE, output.get("truncated"));
        assertEquals(Boolean.TRUE, output.get("skipped"));
    }

    @Test
    void oneOffJobWithoutHandlerFailsSafely() {
        ScheduledJob job = scheduledJobRepository.saveAndFlush(ScheduledJob.createOneOff(
                workspace.getId(), "sys.one_off.missing", "test.no_such_handler", Map.of(),
                Instant.now().minusSeconds(5), null));
        ScheduledJobMaterializer.MaterializeResult result = materializer.materializeOnce();
        assertEquals(0, result.runsCreated());
        ScheduledJob after = scheduledJobRepository.findById(job.getId()).orElseThrow();
        assertEquals(ScheduledJobStatus.FAILED, after.getStatus());
        assertEquals("HANDLER_NOT_FOUND", after.getLastErrorCode());
        assertNull(after.getNextRunAt());
        assertEquals(0, count("SELECT COUNT(*) FROM task_runs WHERE scheduled_job_id = ?", job.getId()));
        assertEquals(0, materializer.materializeOnce().runsCreated());
        assertEquals(0, count("SELECT COUNT(*) FROM task_runs WHERE scheduled_job_id = ?", job.getId()));
        assertEquals(0, runtime("task-one-off-missing").tick().claimed());
    }

    @Test
    void successAndSkippedOutcomes() {
        TaskRun success = createRun("test.success", 3);
        TaskRun skipped = createRun("test.skip", 3);
        WorkerRuntime runtime = runtime("task-success");

        WorkerRuntime.TickResult tick = runtime.tick();
        assertEquals(2, tick.claimed());
        assertEquals(2, tick.succeeded());

        success = taskRunRepository.findById(success.getId()).orElseThrow();
        assertEquals(TaskRunStatus.SUCCEEDED, success.getStatus());
        assertEquals(1, success.getAttempts());
        assertNotNull(success.getStartedAt());
        assertNotNull(success.getFinishedAt());
        assertNotNull(success.getDeadlineAt());
        assertNull(success.getErrorCode());
        assertNull(success.getLockedBy());
        assertEquals(1, ((Number) success.getOutputSummary().get("count")).intValue());

        skipped = taskRunRepository.findById(skipped.getId()).orElseThrow();
        assertEquals(TaskRunStatus.SUCCEEDED, skipped.getStatus());
        assertEquals(Boolean.TRUE, skipped.getOutputSummary().get("skipped"));
        assertEquals("no work", skipped.getOutputSummary().get("reason"));
    }

    @Test
    void retryableFailureBacksOffAndSucceedsOnTheSameRow() {
        FlakyHandler.FAILURES_REMAINING.set(1);
        TaskRun run = createRun("test.flaky", 3);
        WorkerRuntime runtime = runtime("task-flaky");

        Instant firstTick = clock.instant();
        WorkerRuntime.TickResult first = runtime.tick();
        assertEquals(1, first.retried());
        TaskRun afterFirst = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(TaskRunStatus.FAILED, afterFirst.getStatus());
        assertEquals(1, afterFirst.getAttempts());
        assertEquals("PROVIDER_ERROR", afterFirst.getErrorCode());
        assertTrue(afterFirst.getErrorSummary().contains("temporarily unavailable"));
        assertEquals(firstTick.plusSeconds(5), afterFirst.getAvailableAt());
        Instant startedAt = afterFirst.getStartedAt();
        assertNotNull(startedAt);

        assertEquals(0, runtime.tick().claimed());
        clock.advance(Duration.ofSeconds(6));
        WorkerRuntime.TickResult second = runtime.tick();
        assertEquals(1, second.succeeded());

        TaskRun afterSecond = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(run.getId(), afterSecond.getId());
        assertEquals(TaskRunStatus.SUCCEEDED, afterSecond.getStatus());
        assertEquals(2, afterSecond.getAttempts());
        assertEquals(startedAt, afterSecond.getStartedAt());
        assertNotNull(afterSecond.getFinishedAt());
        assertNull(afterSecond.getErrorCode());
        assertEquals(1, count("SELECT COUNT(*) FROM task_runs WHERE workspace_id = ? AND task_type = ?",
                workspace.getId(), "test.flaky"));
        assertEquals(Boolean.TRUE, afterSecond.getOutputSummary().get("ok"));
    }

    @Test
    void exhaustedNonRetryableDataIntegrityAndUnexpectedFailuresGoDead() {
        TaskRun alwaysFail = createRun("test.always_fail", 2);
        TaskRun invalid = createRun("test.invalid", 3);
        TaskRun integrity = createRun("test.data_integrity", 3);
        TaskRun unexpected = createRun("test.unexpected", 3);
        TaskRun nonRetryable = createRun("test.non_retryable", 3);
        WorkerRuntime runtime = runtime("task-dead");

        WorkerRuntime.TickResult first = runtime.tick();
        assertEquals(5, first.claimed());
        assertEquals(1, first.retried());
        assertEquals(4, first.dead());

        TaskRun alwaysFailAfterFirst = taskRunRepository.findById(alwaysFail.getId()).orElseThrow();
        assertEquals(TaskRunStatus.FAILED, alwaysFailAfterFirst.getStatus());
        assertEquals(1, alwaysFailAfterFirst.getAttempts());
        assertEquals("PROVIDER_ERROR", alwaysFailAfterFirst.getErrorCode());

        TaskRun invalidAfter = taskRunRepository.findById(invalid.getId()).orElseThrow();
        assertEquals(TaskRunStatus.DEAD, invalidAfter.getStatus());
        assertEquals(1, invalidAfter.getAttempts());
        assertEquals("VALIDATION_ERROR", invalidAfter.getErrorCode());

        TaskRun integrityAfter = taskRunRepository.findById(integrity.getId()).orElseThrow();
        assertEquals(TaskRunStatus.DEAD, integrityAfter.getStatus());
        assertEquals(1, integrityAfter.getAttempts());
        assertEquals("DATA_INTEGRITY_ERROR", integrityAfter.getErrorCode());

        TaskRun unexpectedAfter = taskRunRepository.findById(unexpected.getId()).orElseThrow();
        assertEquals(TaskRunStatus.DEAD, unexpectedAfter.getStatus());
        assertEquals("HANDLER_UNEXPECTED", unexpectedAfter.getErrorCode());
        assertFalse(unexpectedAfter.getErrorSummary().contains("sensitive"));
        assertNotNull(unexpectedAfter.getFinishedAt());

        TaskRun nonRetryableAfter = taskRunRepository.findById(nonRetryable.getId()).orElseThrow();
        assertEquals(TaskRunStatus.DEAD, nonRetryableAfter.getStatus());
        assertEquals("PERMANENT_FAILURE", nonRetryableAfter.getErrorCode());

        clock.advance(Duration.ofSeconds(6));
        WorkerRuntime.TickResult second = runtime.tick();
        assertEquals(1, second.claimed());
        assertEquals(1, second.dead());
        TaskRun exhausted = taskRunRepository.findById(alwaysFail.getId()).orElseThrow();
        assertEquals(TaskRunStatus.DEAD, exhausted.getStatus());
        assertEquals(2, exhausted.getAttempts());
        assertNotNull(exhausted.getFinishedAt());
        clock.advance(Duration.ofHours(1));
        assertEquals(0, runtime.tick().claimed());
    }

    @Test
    void timeoutOutcomeRetriesWithTimeoutErrorThenDead() {
        TaskRun run = createRun("test.timeout", 3);
        WorkerRuntime runtime = runtime("task-timeout");

        WorkerRuntime.TickResult first = runtime.tick();
        assertEquals(1, first.retried());
        TaskRun afterFirst = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(TaskRunStatus.FAILED, afterFirst.getStatus());
        assertEquals("TIMEOUT", afterFirst.getErrorCode());
        assertEquals(1, afterFirst.getAttempts());
        assertEquals(clock.instant().plusSeconds(5), afterFirst.getAvailableAt());

        clock.advance(Duration.ofSeconds(6));
        assertEquals(1, runtime.tick().retried());
        TaskRun afterSecond = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(2, afterSecond.getAttempts());
        assertEquals("TIMEOUT", afterSecond.getErrorCode());

        clock.advance(Duration.ofSeconds(12));
        assertEquals(1, runtime.tick().dead());
        TaskRun afterThird = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(TaskRunStatus.DEAD, afterThird.getStatus());
        assertEquals(3, afterThird.getAttempts());
        assertEquals("TIMEOUT", afterThird.getErrorCode());
    }

    @Test
    void largeOutputIsTruncated() {
        TaskRun run = createRun("test.big_output", 3);
        assertEquals(1, runtime("task-big").tick().succeeded());
        TaskRun after = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(TaskRunStatus.SUCCEEDED, after.getStatus());
        assertEquals(Boolean.TRUE, after.getOutputSummary().get("truncated"));
        assertFalse(after.getOutputSummary().containsKey("blob"));
    }

    @Test
    void leaseExpiryRecoveryRetriesOnTheSameRow() {
        TaskRun run = createRun("test.success", 3);
        List<WorkItem> claimed = taskQueueAdapter.claimBatch("crashed-worker", 20, Duration.ofMillis(1),
                clock.instant());
        assertTrue(claimed.stream().anyMatch(item -> item.id().equals(run.getId())));
        TaskRun claimedRun = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(TaskRunStatus.RUNNING, claimedRun.getStatus());
        assertEquals("crashed-worker", claimedRun.getLockedBy());
        assertEquals(1, claimedRun.getAttempts());

        clock.advance(Duration.ofSeconds(2));
        WorkerRuntime runtime = runtime("task-recover");
        WorkerRuntime.TickResult recovery = runtime.tick();
        assertTrue(recovery.recovered() >= 1);
        TaskRun recovered = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(TaskRunStatus.FAILED, recovered.getStatus());
        assertEquals(1, recovered.getAttempts());
        assertEquals("TIMEOUT", recovered.getErrorCode());
        assertTrue(recovered.getErrorSummary().contains("lease expired"));

        clock.advance(Duration.ofSeconds(6));
        assertEquals(1, runtime.tick().succeeded());
        TaskRun finalRun = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(TaskRunStatus.SUCCEEDED, finalRun.getStatus());
        assertEquals(2, finalRun.getAttempts());
        assertEquals(1, count("SELECT COUNT(*) FROM task_runs WHERE workspace_id = ? AND task_type = ?",
                workspace.getId(), "test.success"));
    }

    @Test
    void heartbeatExtendsLeaseOnlyForOwningWorker() {
        TaskRun run = createRun("test.success", 3);
        Instant now = clock.instant();
        taskQueueAdapter.claimBatch("worker-owner", 20, Duration.ofSeconds(1), now);
        taskQueueAdapter.heartbeat("worker-owner", List.of(run.getId()), Duration.ofSeconds(60),
                now.plusSeconds(50));
        TaskRun afterHeartbeat = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(now.plusSeconds(50).plusSeconds(60), afterHeartbeat.getLockedUntil());

        taskQueueAdapter.heartbeat("worker-other", List.of(run.getId()), Duration.ofSeconds(60),
                now.plusSeconds(55));
        TaskRun afterOther = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(now.plusSeconds(50).plusSeconds(60), afterOther.getLockedUntil());
    }

    @Test
    void concurrentWorkersExecuteATaskRunOnlyOnce() throws Exception {
        TaskRun run = createRun("test.slow", 3);
        WorkerRuntime first = runtime("task-c1");
        WorkerRuntime second = runtime("task-c2");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<WorkerRuntime.TickResult> a = executor.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return first.tick();
            });
            Future<WorkerRuntime.TickResult> b = executor.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return second.tick();
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int totalClaimed = a.get(30, TimeUnit.SECONDS).claimed() + b.get(30, TimeUnit.SECONDS).claimed();
            assertEquals(1, totalClaimed);
        } finally {
            executor.shutdownNow();
        }
        assertEquals(1, SlowHandler.CALLS.get());
        TaskRun after = taskRunRepository.findById(run.getId()).orElseThrow();
        assertEquals(TaskRunStatus.SUCCEEDED, after.getStatus());
        assertEquals(1, after.getAttempts());
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
