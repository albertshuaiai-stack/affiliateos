package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunStepRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskOutboxRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionRepository;
import com.affiliateos.backend.ai.infrastructure.ModelUsageRecordRepository;
import com.affiliateos.backend.audit.application.AuditContext;
import com.affiliateos.backend.audit.application.AuditLogService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * PB-3 AI retention cleanup (decisions of 2027-01-02; ops/product agreed;
 * 4.8.8 P2 ①/④ hardening).
 *
 * Scope (only AI tables; NEVER audit_logs, ai_decisions, agent_tasks, approvals):
 *  - model_usage_records older than usageDays (default 90)
 *  - agent_run_steps finished and older than stepsDays (default 90); a step still
 *    referenced by an approval or a usage row is kept
 *  - agent_task_outbox rows in status DELIVERED older than outboxDoneDays (30)
 *  - terminal agent_runs finished and older than runsDays (365), only when no
 *    step / usage / outbox / Decision references the run AND it is not any
 *    agent_tasks.final_run_id (tasks are never auto-deleted, so their final run
 *    is kept too - no dangling task->run reference)
 *
 * Safety (4.8.8 P2 ④): off by default (enabled=false); dryRun=true by default
 * (counts only, no deletes); in-process guard (AtomicBoolean) so one instance
 * never runs two cleanups at once; each batch is its own short transaction that
 * first takes pg_try_advisory_xact_lock (auto-released on commit/rollback). If
 * the first batch cannot take the lock, the run is skipped (another instance is
 * cleaning). Batches are limited by batchSize (<=1000), maxBatchesPerTable and a
 * wall-clock time budget maxRunMillis (default 4 min); when the budget or the
 * lock is exhausted the run stops and records "stopped" (NONE/BUDGET/LOCK_LOST)
 * in the audit/logs. Deletes are guarded and idempotent, so a later run simply
 * continues. Every non-skipped run (including dry-run) audits
 * AI_RETENTION_CLEANUP (actor SYSTEM, no workspace, counts only) in its own
 * transaction.
 */
public class AiRetentionService {

    private static final Logger log = LoggerFactory.getLogger(AiRetentionService.class);
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    /** "AIRETENT" as a stable 64-bit advisory lock key. */
    private static final long ADVISORY_LOCK_KEY = 0x4149_5245_5445_4E54L;
    private static final String RESOURCE_TYPE = "AI_RETENTION";

    private final AiRetentionProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final ModelUsageRecordRepository usageRepository;
    private final AgentRunStepRepository stepRepository;
    private final AgentTaskOutboxRepository outboxRepository;
    private final AgentRunRepository runRepository;
    private final AiDecisionRepository decisionRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;
    private final AiMetrics metrics;

    public AiRetentionService(
            AiRetentionProperties properties,
            PlatformTransactionManager transactionManager,
            ModelUsageRecordRepository usageRepository,
            AgentRunStepRepository stepRepository,
            AgentTaskOutboxRepository outboxRepository,
            AgentRunRepository runRepository,
            AiDecisionRepository decisionRepository,
            AuditLogService auditLogService,
            Clock clock,
            AiMetrics metrics
    ) {
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.usageRepository = usageRepository;
        this.stepRepository = stepRepository;
        this.outboxRepository = outboxRepository;
        this.runRepository = runRepository;
        this.decisionRepository = decisionRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
        this.metrics = metrics;
    }

    public record Result(
            boolean dryRun,
            boolean skipped,
            long usageDeleted,
            long stepsDeleted,
            long outboxDeleted,
            long runsDeleted,
            int batches,
            long elapsedMs
    ) {
    }

    private record Batch(boolean locked, int deleted) {
        static Batch lockLost() {
            return new Batch(true, 0);
        }

        static Batch of(int deleted) {
            return new Batch(false, deleted);
        }
    }

    private interface DeleteBatch {
        int delete();
    }

    private record TableStep(DeleteBatch delete) {
    }

    public Result cleanup() {
        long started = System.nanoTime();
        if (!RUNNING.compareAndSet(false, true)) {
            log.info("AI retention skipped: a cleanup is already running in this instance");
            return new Result(properties.isDryRun(), true, 0, 0, 0, 0, 0, 0);
        }
        try {
            Result result = properties.isDryRun() ? dryRun(started) : clean(started);
            long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
            if (!result.skipped()) {
                report(result, elapsedMs);
            }
            return result;
        } catch (RuntimeException exception) {
            long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
            metrics.retentionRun("FAILED");
            log.warn("AI retention failed: {} elapsedMs={}", exception.getClass().getSimpleName(), elapsedMs);
            throw exception;
        } finally {
            RUNNING.set(false);
        }
    }

    // ------------------------------------------------------------- dry run

    private Result dryRun(long startedNanos) {
        Instant now = clock.instant();
        int batch = properties.safeBatchSize();
        Window window = window(now);
        Result result = transactionTemplate.execute(status -> {
            if (!decisionRepository.tryAdvisoryXactLock(ADVISORY_LOCK_KEY)) {
                log.info("AI retention skipped: advisory lock is held by another instance");
                return new Result(true, true, 0, 0, 0, 0, 0, 0);
            }
            long usage = usageRepository.countExpired(window.usageCutoff());
            long steps = stepRepository.countExpired(window.stepsCutoff());
            long outbox = outboxRepository.countDeliveredBefore(window.outboxCutoff());
            long runs = runRepository.countExpired(window.runsCutoff());
            long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;
            audit(true, "NONE", usage, steps, outbox, runs, 0, batch, window, elapsedMs);
            return new Result(true, false, usage, steps, outbox, runs, 0, elapsedMs);
        });
        return result == null ? new Result(true, true, 0, 0, 0, 0, 0, 0) : result;
    }

    // ------------------------------------------------------------- cleanup

    private Result clean(long startedNanos) {
        Instant now = clock.instant();
        int batch = properties.safeBatchSize();
        int maxBatches = properties.safeMaxBatchesPerTable();
        long deadline = startedNanos + properties.safeMaxRunMillis() * 1_000_000L;
        Window window = window(now);
        TableStep[] tables = new TableStep[]{
                new TableStep(() -> usageRepository.deleteExpired(window.usageCutoff(), batch)),
                new TableStep(() -> stepRepository.deleteExpired(window.stepsCutoff(), batch)),
                new TableStep(() -> outboxRepository.deleteDeliveredBefore(window.outboxCutoff(), batch)),
                new TableStep(() -> runRepository.deleteExpired(window.runsCutoff(), batch)),
        };
        long[] deleted = new long[tables.length];
        int batches = 0;
        boolean skipped = false;
        String stopped = "NONE";
        outer:
        for (int table = 0; table < tables.length; table++) {
            int executed = 0;
            while (executed < maxBatches) {
                if (System.nanoTime() >= deadline) {
                    stopped = "BUDGET";
                    break outer;
                }
                DeleteBatch deleteBatch = tables[table].delete();
                Batch outcome = transactionTemplate.execute(status -> {
                    if (!decisionRepository.tryAdvisoryXactLock(ADVISORY_LOCK_KEY)) {
                        return Batch.lockLost();
                    }
                    return Batch.of(deleteBatch.delete());
                });
                if (outcome == null || outcome.locked()) {
                    if (batches == 0) {
                        skipped = true;
                        log.info("AI retention skipped: advisory lock is held by another instance");
                    } else {
                        stopped = "LOCK_LOST";
                    }
                    break outer;
                }
                batches++;
                executed++;
                deleted[table] += outcome.deleted();
                if (outcome.deleted() < batch) {
                    break;
                }
            }
        }
        if (skipped) {
            return new Result(false, true, 0, 0, 0, 0, 0, 0);
        }
        long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;
        String finalStopped = stopped;
        long usage = deleted[0];
        long steps = deleted[1];
        long outbox = deleted[2];
        long runs = deleted[3];
        int executedBatches = batches;
        transactionTemplate.executeWithoutResult(status -> {
            // The audit row only reports this run's own counts; it does not need the mutex.
            audit(false, finalStopped, usage, steps, outbox, runs, executedBatches, batch, window, elapsedMs);
        });
        return new Result(false, false, usage, steps, outbox, runs, executedBatches, elapsedMs);
    }

    private void audit(
            boolean dryRun, String stopped, long usage, long steps, long outbox, long runs,
            int batches, int batchSize, Window window, long elapsedMs) {
        auditLogService.recordSuccess(
                null, null, "AI_RETENTION_CLEANUP", RESOURCE_TYPE, "global",
                AiAudit.metadata(
                        "dryRun", dryRun,
                        "stopped", stopped,
                        "usageDeleted", usage,
                        "stepsDeleted", steps,
                        "outboxDeleted", outbox,
                        "runsDeleted", runs,
                        "batches", batches,
                        "batchSize", batchSize,
                        "usageDays", window.usageDays(),
                        "stepsDays", window.stepsDays(),
                        "outboxDoneDays", window.outboxDays(),
                        "runsDays", window.runsDays(),
                        "elapsedMs", elapsedMs,
                        "trigger", "SYSTEM"),
                new AuditContext(AuditContext.ACTOR_SYSTEM, null, null, null, null));
    }

    private void report(Result result, long elapsedMs) {
        String outcome = result.dryRun() ? "DRY_RUN" : "CLEANED";
        metrics.retentionRun(outcome);
        metrics.retentionDeleted("model_usage_records", result.usageDeleted());
        metrics.retentionDeleted("agent_run_steps", result.stepsDeleted());
        metrics.retentionDeleted("agent_task_outbox", result.outboxDeleted());
        metrics.retentionDeleted("agent_runs", result.runsDeleted());
        metrics.retentionDuration(Duration.ofMillis(elapsedMs));
        log.info("AI retention: dryRun={} usageDeleted={} stepsDeleted={} outboxDeleted={} runsDeleted={} "
                        + "batches={} elapsedMs={}",
                result.dryRun(), result.usageDeleted(), result.stepsDeleted(), result.outboxDeleted(),
                result.runsDeleted(), result.batches(), elapsedMs);
    }

    private Window window(Instant now) {
        int stepsDays = AiRetentionProperties.effectiveDays(properties.getStepsDays(), 90);
        int usageDays = AiRetentionProperties.effectiveDays(properties.getUsageDays(), 90);
        int outboxDays = AiRetentionProperties.effectiveDays(properties.getOutboxDoneDays(), 30);
        int runsDays = AiRetentionProperties.effectiveDays(properties.getRunsDays(), 365);
        return new Window(stepsDays, usageDays, outboxDays, runsDays,
                cut(now, usageDays), cut(now, stepsDays), cut(now, outboxDays), cut(now, runsDays));
    }

    private record Window(
            int stepsDays,
            int usageDays,
            int outboxDays,
            int runsDays,
            OffsetDateTime usageCutoff,
            OffsetDateTime stepsCutoff,
            OffsetDateTime outboxCutoff,
            OffsetDateTime runsCutoff
    ) {
    }

    private static OffsetDateTime cut(Instant now, int days) {
        return OffsetDateTime.ofInstant(now.minus(Duration.ofDays(days)), ZoneOffset.UTC);
    }
}
