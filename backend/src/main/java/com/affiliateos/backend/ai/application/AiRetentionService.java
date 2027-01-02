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
import java.util.function.IntSupplier;

/**
 * PB-3 AI retention cleanup (decision of 2027-01-02, ops/product agreed).
 *
 * Scope (only AI tables; NEVER audit_logs, ai_decisions, agent_tasks):
 *  - model_usage_records older than usageDays (default 90)
 *  - agent_run_steps finished and older than stepsDays (default 90); a step that
 *    is still referenced by an approval or a usage row is kept
 *  - agent_task_outbox rows in status DELIVERED older than outboxDoneDays (30)
 *  - terminal agent_runs finished and older than runsDays (365), only when no
 *    step / usage / outbox / ai_decisions row references the run (a run that is
 *    the source of a retained Decision is therefore never deleted)
 *
 * Safety: off by default (enabled=false); dryRun=true by default (counts only,
 * no deletes); the whole run is one short-ish transaction holding
 * pg_try_advisory_xact_lock so two instances never clean concurrently, plus an
 * in-process guard; each statement deletes at most batchSize (<=1000) rows and
 * loops up to maxBatchesPerTable; deletes/elapsed/failure counters are logged,
 * emitted as metrics and audited as AI_RETENTION_CLEANUP (system actor, no
 * workspace; metadata carries counts only).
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

    public Result cleanup() {
        long started = System.nanoTime();
        if (!RUNNING.compareAndSet(false, true)) {
            log.info("AI retention skipped: a cleanup is already running in this instance");
            return new Result(properties.isDryRun(), true, 0, 0, 0, 0, 0, 0);
        }
        try {
            Result result = transactionTemplate.execute(status -> runInTransaction(started));
            if (result == null) {
                throw new IllegalStateException("AI retention transaction returned no result");
            }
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

    private Result runInTransaction(long startedNanos) {
        if (!decisionRepository.tryAdvisoryXactLock(ADVISORY_LOCK_KEY)) {
            log.info("AI retention skipped: advisory lock is held by another instance");
            return new Result(properties.isDryRun(), true, 0, 0, 0, 0, 0, 0);
        }
        Instant now = clock.instant();
        boolean dryRun = properties.isDryRun();
        int batch = properties.safeBatchSize();
        int maxBatches = properties.safeMaxBatchesPerTable();
        int stepsDays = AiRetentionProperties.effectiveDays(properties.getStepsDays(), 90);
        int usageDays = AiRetentionProperties.effectiveDays(properties.getUsageDays(), 90);
        int outboxDays = AiRetentionProperties.effectiveDays(properties.getOutboxDoneDays(), 30);
        int runsDays = AiRetentionProperties.effectiveDays(properties.getRunsDays(), 365);
        OffsetDateTime usageCutoff = cut(now, usageDays);
        OffsetDateTime stepsCutoff = cut(now, stepsDays);
        OffsetDateTime outboxCutoff = cut(now, outboxDays);
        OffsetDateTime runsCutoff = cut(now, runsDays);

        int[] batches = {0};
        // Order matters: usage before steps (usage.step_id FK), steps/usage/outbox before runs.
        long usage = dryRun
                ? usageRepository.countExpired(usageCutoff)
                : deleteInBatches(() -> usageRepository.deleteExpired(usageCutoff, batch), batch, maxBatches, batches);
        long steps = dryRun
                ? stepRepository.countExpired(stepsCutoff)
                : deleteInBatches(() -> stepRepository.deleteExpired(stepsCutoff, batch), batch, maxBatches, batches);
        long outbox = dryRun
                ? outboxRepository.countDeliveredBefore(outboxCutoff)
                : deleteInBatches(() -> outboxRepository.deleteDeliveredBefore(outboxCutoff, batch),
                batch, maxBatches, batches);
        long runs = dryRun
                ? runRepository.countExpired(runsCutoff)
                : deleteInBatches(() -> runRepository.deleteExpired(runsCutoff, batch), batch, maxBatches, batches);

        long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;
        auditLogService.recordSuccess(
                null, null, "AI_RETENTION_CLEANUP", RESOURCE_TYPE, "global",
                AiAudit.metadata(
                        "dryRun", dryRun,
                        "usageDeleted", usage,
                        "stepsDeleted", steps,
                        "outboxDeleted", outbox,
                        "runsDeleted", runs,
                        "batches", batches[0],
                        "batchSize", batch,
                        "usageDays", usageDays,
                        "stepsDays", stepsDays,
                        "outboxDoneDays", outboxDays,
                        "runsDays", runsDays,
                        "elapsedMs", elapsedMs,
                        "trigger", "SYSTEM"),
                new AuditContext(AuditContext.ACTOR_SYSTEM, null, null, null, null));
        return new Result(dryRun, false, usage, steps, outbox, runs, batches[0], elapsedMs);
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

    private static long deleteInBatches(IntSupplier deleteBatch, int batch, int maxBatches, int[] batches) {
        long total = 0L;
        int executed = 0;
        while (executed < maxBatches) {
            int deleted = deleteBatch.getAsInt();
            executed++;
            total += deleted;
            if (deleted < batch) {
                break;
            }
        }
        batches[0] += executed;
        return total;
    }

    private static OffsetDateTime cut(Instant now, int days) {
        return OffsetDateTime.ofInstant(now.minus(Duration.ofDays(days)), ZoneOffset.UTC);
    }
}
