package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.domain.AgentApproval;
import com.affiliateos.backend.ai.domain.AgentRun;
import com.affiliateos.backend.ai.domain.AgentTask;
import com.affiliateos.backend.ai.domain.AgentTaskOutbox;
import com.affiliateos.backend.ai.domain.AgentTool;
import com.affiliateos.backend.ai.domain.AgentVersion;
import com.affiliateos.backend.ai.domain.AgentVersionTool;
import com.affiliateos.backend.ai.domain.AiDecision;
import com.affiliateos.backend.ai.domain.PromptVersion;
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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 4.8.3 dispatch worker + sweepers (design 搂11 step 4, 搂6.2).
 *
 * Flow per outbox event: short tx claim (SKIP LOCKED + lease) -> short tx
 * prepare (lock Workspace/Task; QUEUED -> RUNNING; create run) -> external
 * HTTP call OUTSIDE any transaction -> short tx record outcome. Failure of the
 * start call: run FAILED, task back to QUEUED until maxAttempts (new dispatch
 * event with backoff), then task FAILED / event DEAD. Control events
 * (PAUSE/RESUME/CANCEL) call the runtime cooperatively. Sweepers expire
 * PENDING approvals and time out stale RUNNING tasks.
 *
 * No business write happens here: the worker only drives 4.8's own tables and
 * calls the Python runtime port.
 */
public class AiWorkerService {

    private static final Logger log = LoggerFactory.getLogger(AiWorkerService.class);
    private static final String RESOURCE_TASK = "AGENT_TASK";
    private static final String RESOURCE_APPROVAL = "AGENT_APPROVAL";
    private static final String DEFAULT_COST_CURRENCY = "USD";

    private final AiWorkerProperties properties;
    private final AgentRuntimeClient runtimeClient;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final AgentTaskRepository taskRepository;
    private final AgentRunRepository runRepository;
    private final AgentVersionRepository agentVersionRepository;
    private final PromptVersionRepository promptVersionRepository;
    private final AgentVersionToolRepository agentVersionToolRepository;
    private final AgentToolRepository agentToolRepository;
    private final AgentTaskOutboxRepository outboxRepository;
    private final AgentApprovalRepository approvalRepository;
    private final AiDecisionRepository decisionRepository;
    private final AuditLogService auditLogService;
    private final AiMetrics metrics;

    public AiWorkerService(
            AiWorkerProperties properties,
            AgentRuntimeClient runtimeClient,
            PlatformTransactionManager transactionManager,
            Clock clock,
            AgentTaskRepository taskRepository,
            AgentRunRepository runRepository,
            AgentVersionRepository agentVersionRepository,
            PromptVersionRepository promptVersionRepository,
            AgentVersionToolRepository agentVersionToolRepository,
            AgentToolRepository agentToolRepository,
            AgentTaskOutboxRepository outboxRepository,
            AgentApprovalRepository approvalRepository,
            AiDecisionRepository decisionRepository,
            AuditLogService auditLogService,
            AiMetrics metrics
    ) {
        this.properties = properties;
        this.runtimeClient = runtimeClient;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.taskRepository = taskRepository;
        this.runRepository = runRepository;
        this.agentVersionRepository = agentVersionRepository;
        this.promptVersionRepository = promptVersionRepository;
        this.agentVersionToolRepository = agentVersionToolRepository;
        this.agentToolRepository = agentToolRepository;
        this.outboxRepository = outboxRepository;
        this.approvalRepository = approvalRepository;
        this.decisionRepository = decisionRepository;
        this.auditLogService = auditLogService;
        this.metrics = metrics;
    }

    public record TickResult(int eventsProcessed, int approvalsExpired, int runsTimedOut,
                             int staleClaimsRecovered) {
    }

    /** One worker tick: outbox events, approval expiry, stale-run timeouts, exhausted claims. */
    public TickResult tick() {
        int events = processOutboxEvents();
        int approvalsExpired = expireApprovals();
        int runsTimedOut = timeOutStaleRuns();
        int staleClaimsRecovered = recoverExhaustedClaims();
        return new TickResult(events, approvalsExpired, runsTimedOut, staleClaimsRecovered);
    }

    // ------------------------------------------------------------ outbox

    public int processOutboxEvents() {
        Instant now = currentTime();
        List<ClaimedEvent> claimed = transactionTemplate.execute(status -> claimEvents(now));
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        int processed = 0;
        for (ClaimedEvent event : claimed) {
            try {
                if (event.eventType() == AgentTaskOutbox.EventType.DISPATCH_RUN) {
                    dispatch(event);
                } else {
                    control(event);
                }
                processed++;
            } catch (RuntimeException exception) {
                log.warn("AI outbox event {} failed: {}", event.id(), exception.getClass().getSimpleName());
            }
        }
        return processed;
    }

    /**
     * DB-precision-aligned "now" (P1-2): PostgreSQL timestamptz stores microseconds,
     * so SQL parameters and in-memory domain guards must use the same microsecond
     * value; otherwise a nanosecond clock can make `available_at <= :now` true in
     * SQL while the loaded entity row fails the strict in-memory comparison.
     */
    private Instant currentTime() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private List<ClaimedEvent> claimEvents(Instant now) {
        // OffsetDateTime (timestamptz) so the comparison with available_at is timezone-correct.
        List<AgentTaskOutbox> events = outboxRepository.findClaimableForUpdate(
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC), properties.getBatchSize());
        List<ClaimedEvent> claimed = new ArrayList<>();
        for (AgentTaskOutbox event : events) {
            event.claim(properties.getWorkerId(), now, properties.getLease());
            claimed.add(new ClaimedEvent(event.getId(), event.getWorkspaceId(), event.getTaskId(),
                    event.getRunId(), event.getEventType()));
        }
        if (!events.isEmpty()) {
            outboxRepository.saveAllAndFlush(events);
        }
        return claimed;
    }

    private void dispatch(ClaimedEvent event) {
        DispatchPlan plan = transactionTemplate.execute(status -> prepareDispatch(event));
        if (plan == null) {
            return;
        }
        try {
            runtimeClient.startRun(plan.command());
        } catch (RuntimeException exception) {
            boolean retryable = !(exception instanceof AgentRuntimeClient.AgentRuntimeUnavailableException unavailable)
                    || unavailable.retryable();
            String errorCode = exception instanceof AgentRuntimeClient.AgentRuntimeUnavailableException unavailable
                    ? unavailable.errorCode() : "AGENT_RUNTIME_ERROR";
            transactionTemplate.executeWithoutResult(
                    status -> handleDispatchFailure(event, plan.runId(), errorCode, retryable));
            if (retryable) {
                // Transport failure (timeout / 5xx): the runtime may have already started the run;
                // cancel the orphan run best-effort before the next attempt uses a new runId.
                cancelOrphanRun(plan.runId());
            }
            return;
        }
        transactionTemplate.executeWithoutResult(status -> outboxRepository.findByIdForUpdate(event.id()).ifPresent(outbox -> {
            if (isOwnedBy(outbox)) {
                outbox.markDelivered(currentTime());
                outboxRepository.saveAndFlush(outbox);
                metrics.dispatch("DELIVERED");
            }
        }));
    }

    private DispatchPlan prepareDispatch(ClaimedEvent event) {
        Instant now = currentTime();
        AgentTask task = taskRepository.findByIdAndWorkspaceIdForUpdate(event.taskId(), event.workspaceId()).orElse(null);
        AgentTaskOutbox outbox = outboxRepository.findByIdForUpdate(event.id()).orElse(null);
        if (outbox == null || !isOwnedBy(outbox)) {
            // Lost the lease to another worker (P1-1 / P2-5): never touch task/run/outbox here.
            return null;
        }
        if (task == null || task.getStatus() != AgentTask.Status.QUEUED) {
            // Stale dispatch event (task cancelled/paused/finished): drop it without calling the runtime.
            outbox.markDelivered(now);
            outboxRepository.saveAndFlush(outbox);
            return null;
        }
        AgentVersion version = agentVersionRepository.findByIdAndWorkspaceId(task.getAgentVersionId(), event.workspaceId())
                .orElse(null);
        if (version == null) {
            failTaskExhausted(task, outbox, "AGENT_VERSION_NOT_FOUND", 0, now);
            return null;
        }
        int attempt = runRepository.findFirstByTaskIdAndWorkspaceIdOrderByAttemptDesc(task.getId(), event.workspaceId())
                .map(run -> run.getAttempt() + 1)
                .orElse(1);
        if (attempt > properties.getMaxAttempts()) {
            failTaskExhausted(task, outbox, "AGENT_RETRY_EXHAUSTED", attempt - 1, now);
            return null;
        }
        task.markRunning(now);
        AgentRun run;
        try {
            run = AgentRun.start(
                    event.workspaceId(), task.getId(), attempt, version.getId(), version.getPromptVersionId(),
                    version.getModel(), DEFAULT_COST_CURRENCY, now);
        } catch (IllegalArgumentException exception) {
            failTaskExhausted(task, outbox, "VALIDATION_FAILED", attempt - 1, now);
            return null;
        }
        runRepository.saveAndFlush(run);
        task.attachRun(run.getId(), now);
        taskRepository.saveAndFlush(task);
        PromptVersion prompt = promptVersionRepository.findById(version.getPromptVersionId()).orElse(null);
        int timeoutSeconds = task.getTimeoutSeconds() == null ? version.getTimeoutSeconds() : task.getTimeoutSeconds();
        AgentRuntimeClient.RunStartCommand command = new AgentRuntimeClient.RunStartCommand(
                run.getId(), task.getId(), event.workspaceId(), version.getId(), task.getInput(), task.getContext(),
                renderPrompt(prompt, task.getInput()), version.getModel(), version.getModelParams(),
                runtimeTools(version, event.workspaceId()), timeoutSeconds, task.getMaxTokens(), task.getMaxCost());
        return new DispatchPlan(run.getId(), command);
    }

    private void handleDispatchFailure(ClaimedEvent event, UUID runId, String errorCode, boolean retryable) {
        Instant now = currentTime();
        AgentTask task = taskRepository.findByIdAndWorkspaceIdForUpdate(event.taskId(), event.workspaceId()).orElse(null);
        AgentRun run = runRepository.findByIdAndWorkspaceIdForUpdate(runId, event.workspaceId()).orElse(null);
        AgentTaskOutbox outbox = outboxRepository.findByIdForUpdate(event.id()).orElse(null);
        boolean owner = outbox != null && isOwnedBy(outbox);
        if (run != null && run.getStatus() == AgentRun.Status.RUNNING) {
            run.fail(errorCode, "AI runtime start failed", now);
            runRepository.saveAndFlush(run);
        }
        if (!owner) {
            // The lease was lost to another worker: do not change task/outbox state.
            return;
        }
        int attempt = run == null ? 0 : run.getAttempt();
        if (task == null) {
            if (retryable) {
                outbox.markFailed(errorCode, backoff(attempt), now);
            } else {
                outbox.markDead(errorCode, now);
            }
            outboxRepository.saveAndFlush(outbox);
            metrics.dispatch(retryable ? "RETRY" : "DEAD");
            return;
        }
        if (!retryable) {
            // 4xx (other than 429): non-transient rejection -> fail fast, no further attempts.
            if (task.getStatus() == AgentTask.Status.RUNNING) {
                task.fail(run == null ? null : run.getId(), errorCode, now);
                taskRepository.saveAndFlush(task);
            }
            outbox.markDead(errorCode, now);
            outboxRepository.saveAndFlush(outbox);
            auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(), "AGENT_TASK_FAILED",
                    RESOURCE_TASK, task.getId().toString(), AiAudit.metadata(
                            "runId", run == null ? null : run.getId().toString(),
                            "attempt", attempt, "errorCode", errorCode, "trigger", "SYSTEM"));
            metrics.dispatch("DEAD");
            return;
        }
        if (attempt < properties.getMaxAttempts()) {
            if (task.getStatus() == AgentTask.Status.RUNNING) {
                task.requeue(now);
                taskRepository.saveAndFlush(task);
            }
            outbox.markFailed(errorCode, backoff(attempt), now);
            outboxRepository.saveAndFlush(outbox);
            auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(), "AGENT_TASK_FAILED",
                    RESOURCE_TASK, task.getId().toString(), AiAudit.metadata(
                            "runId", run == null ? null : run.getId().toString(),
                            "attempt", attempt, "errorCode", errorCode, "trigger", "SYSTEM"));
            metrics.dispatch("RETRY");
            return;
        }
        if (task.getStatus() == AgentTask.Status.RUNNING) {
            task.fail(run == null ? null : run.getId(), "AGENT_RETRY_EXHAUSTED", now);
            taskRepository.saveAndFlush(task);
        }
        outbox.markDead("AGENT_RETRY_EXHAUSTED", now);
        outboxRepository.saveAndFlush(outbox);
        auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(), "AGENT_TASK_FAILED",
                RESOURCE_TASK, task.getId().toString(), AiAudit.metadata(
                        "runId", run == null ? null : run.getId().toString(),
                        "attempt", attempt, "errorCode", "AGENT_RETRY_EXHAUSTED", "trigger", "SYSTEM"));
        auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(), "AGENT_RETRY_EXHAUSTED",
                RESOURCE_TASK, task.getId().toString(), AiAudit.metadata(
                        "attempts", attempt, "trigger", "SYSTEM"));
        metrics.dispatch("EXHAUSTED");
    }

    private void failTaskExhausted(AgentTask task, AgentTaskOutbox outbox, String errorCode, int attempts, Instant now) {
        if (task.getStatus() == AgentTask.Status.QUEUED) {
            task.fail(null, errorCode, now);
            taskRepository.saveAndFlush(task);
        }
        outbox.markDead(errorCode, now);
        outboxRepository.saveAndFlush(outbox);
        auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(), "AGENT_TASK_FAILED",
                RESOURCE_TASK, task.getId().toString(), AiAudit.metadata(
                        "attempt", attempts, "errorCode", errorCode, "trigger", "SYSTEM"));
        auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(), "AGENT_RETRY_EXHAUSTED",
                RESOURCE_TASK, task.getId().toString(), AiAudit.metadata(
                        "attempts", attempts, "trigger", "SYSTEM"));
    }

    private void control(ClaimedEvent event) {
        UUID runId = event.runId();
        if (runId == null) {
            runId = transactionTemplate.execute(status -> taskRepository
                    .findByIdAndWorkspaceId(event.taskId(), event.workspaceId())
                    .map(AgentTask::getFinalRunId)
                    .orElse(null));
        }
        if (runId == null) {
            deliver(event);
            return;
        }
        try {
            switch (event.eventType()) {
                case PAUSE_RUN -> runtimeClient.pauseRun(runId);
                case RESUME_RUN -> runtimeClient.resumeRun(runId);
                case CANCEL_RUN -> runtimeClient.cancelRun(runId);
                default -> {
                    // EXPIRE_APPROVAL is handled by the approval sweeper.
                }
            }
        } catch (RuntimeException exception) {
            boolean retryable = !(exception instanceof AgentRuntimeClient.AgentRuntimeUnavailableException unavailable)
                    || unavailable.retryable();
            String errorCode = exception instanceof AgentRuntimeClient.AgentRuntimeUnavailableException unavailable
                    ? unavailable.errorCode() : "AGENT_RUNTIME_ERROR";
            transactionTemplate.executeWithoutResult(status -> outboxRepository.findByIdForUpdate(event.id()).ifPresent(outbox -> {
                if (!isOwnedBy(outbox)) {
                    return;
                }
                if (retryable) {
                    outbox.markFailed(errorCode, backoff(outbox.getAttempts()), currentTime());
                } else {
                    outbox.markDead(errorCode, currentTime());
                }
                outboxRepository.saveAndFlush(outbox);
            }));
            return;
        }
        deliver(event);
    }

    private void deliver(ClaimedEvent event) {
        transactionTemplate.executeWithoutResult(status -> outboxRepository.findByIdForUpdate(event.id()).ifPresent(outbox -> {
            if (isOwnedBy(outbox)) {
                outbox.markDelivered(currentTime());
                outboxRepository.saveAndFlush(outbox);
                metrics.dispatch("DELIVERED");
            }
        }));
    }

    /** True only while this worker still owns the claimed event (P1-1 / P2-5). */
    private boolean isOwnedBy(AgentTaskOutbox outbox) {
        return outbox.getStatus() == AgentTaskOutbox.Status.CLAIMED
                && properties.getWorkerId().equals(outbox.getClaimedBy());
    }

    private void cancelOrphanRun(UUID runId) {
        try {
            runtimeClient.cancelRun(runId);
        } catch (RuntimeException exception) {
            log.warn("AI runtime cancel of orphan run failed: runId={} reason={}", runId,
                    exception.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------ approval expiry

    public int expireApprovals() {
        Integer expired = transactionTemplate.execute(status -> {
            Instant now = currentTime();
            List<AgentApproval> candidates = approvalRepository.findByStatusAndExpiresAtLessThanEqual(
                    AgentApproval.Status.PENDING, now, PageRequest.of(0, properties.getApprovalBatchSize()));
            int count = 0;
            for (AgentApproval candidate : candidates) {
                AgentApproval approval = approvalRepository
                        .findByIdAndWorkspaceIdForUpdate(candidate.getId(), candidate.getWorkspaceId())
                        .orElse(null);
                if (approval == null || approval.getStatus() != AgentApproval.Status.PENDING
                        || !approval.isExpired(now)) {
                    continue;
                }
                approval.markExpired(now);
                if (approval.getDecisionId() != null) {
                    AiDecision decision = decisionRepository
                            .findByIdAndWorkspaceIdForUpdate(approval.getDecisionId(), approval.getWorkspaceId())
                            .orElse(null);
                    if (decision != null && decision.getStatus() == AiDecision.Status.PENDING_APPROVAL
                            && approval.getId().equals(decision.getApprovalId())) {
                        decision.expire(now);
                        decisionRepository.save(decision);
                    }
                }
                approvalRepository.saveAndFlush(approval);
                auditLogService.recordSuccess(approval.getActorUserId(), approval.getWorkspaceId(),
                        "AGENT_APPROVAL_EXPIRED", RESOURCE_APPROVAL, approval.getId().toString(),
                        AiAudit.metadata("approvalId", approval.getId().toString(),
                                "actionType", approval.getActionType(),
                                "expiresAt", approval.getExpiresAt().toString(), "trigger", "SYSTEM"));
                count++;
            }
            return count;
        });
        return expired == null ? 0 : expired;
    }

    // -------------------------------------------------------- run timeouts

    public int timeOutStaleRuns() {
        List<UUID> toCancel = new ArrayList<>();
        Integer timedOut = transactionTemplate.execute(status -> {
            Instant now = currentTime();
            List<AgentTask> candidates = taskRepository.findByStatus(
                    AgentTask.Status.RUNNING, PageRequest.of(0, properties.getTimeoutBatchSize())).getContent();
            int count = 0;
            for (AgentTask candidate : candidates) {
                AgentTask task = taskRepository
                        .findByIdAndWorkspaceIdForUpdate(candidate.getId(), candidate.getWorkspaceId())
                        .orElse(null);
                if (task == null || task.getStatus() != AgentTask.Status.RUNNING) {
                    continue;
                }
                int timeoutSeconds = task.getTimeoutSeconds() == null ? 600 : task.getTimeoutSeconds();
                if (task.getStartedAt() == null || task.getStartedAt().plusSeconds(timeoutSeconds).isAfter(now)) {
                    continue;
                }
                AgentRun run = runRepository
                        .findFirstByTaskIdAndWorkspaceIdAndStatusOrderByAttemptDesc(
                                task.getId(), task.getWorkspaceId(), AgentRun.Status.RUNNING)
                        .orElse(null);
                UUID runId = run == null ? task.getFinalRunId() : run.getId();
                if (run != null) {
                    run.timeOut(now);
                    runRepository.saveAndFlush(run);
                }
                task.timeOut(runId, now);
                taskRepository.saveAndFlush(task);
                if (runId != null) {
                    toCancel.add(runId);
                }
                auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(), "AGENT_TASK_TIMED_OUT",
                        RESOURCE_TASK, task.getId().toString(), AiAudit.metadata(
                                "runId", runId == null ? null : runId.toString(),
                                "attempt", run == null ? null : run.getAttempt(),
                                "errorCode", "TIMEOUT", "trigger", "SYSTEM"));
                count++;
            }
            return count;
        });
        // Cooperative cancel is best-effort and happens outside the transaction.
        for (UUID runId : toCancel) {
            try {
                runtimeClient.cancelRun(runId);
            } catch (RuntimeException exception) {
                log.warn("AI runtime cancel after timeout failed: runId={} reason={}", runId,
                        exception.getClass().getSimpleName());
            }
        }
        return timedOut == null ? 0 : timedOut;
    }

    // ------------------------------------------------- exhausted claim sweep

    /**
     * P2-①: a CLAIMED event whose lease expired with attempts >= max_attempts can
     * never be reclaimed by the claim query, leaving it stuck forever. Sweep it
     * to DEAD, fail the still-active task and audit (system actor=requested_by).
     */
    public int recoverExhaustedClaims() {
        Integer recovered = transactionTemplate.execute(status -> {
            Instant now = currentTime();
            List<AgentTaskOutbox> candidates = outboxRepository.findExhaustedClaimsForUpdate(
                    OffsetDateTime.ofInstant(now, ZoneOffset.UTC), properties.getBatchSize());
            int count = 0;
            for (AgentTaskOutbox candidate : candidates) {
                AgentTask task = taskRepository
                        .findByIdAndWorkspaceIdForUpdate(candidate.getTaskId(), candidate.getWorkspaceId())
                        .orElse(null);
                AgentRun latestRun = runRepository
                        .findFirstByTaskIdAndWorkspaceIdOrderByAttemptDesc(
                                candidate.getTaskId(), candidate.getWorkspaceId())
                        .orElse(null);
                // Re-validate after locking.
                if (candidate.getStatus() != AgentTaskOutbox.Status.CLAIMED
                        || candidate.getLeaseExpiresAt() == null
                        || candidate.getLeaseExpiresAt().isAfter(now)
                        || candidate.getAttempts() < candidate.getMaxAttempts()) {
                    continue;
                }
                if (latestRun != null && latestRun.getStatus() == AgentRun.Status.RUNNING) {
                    latestRun.fail("AGENT_RETRY_EXHAUSTED", "Dispatch attempts exhausted", now);
                    runRepository.saveAndFlush(latestRun);
                }
                candidate.markDead("AGENT_RETRY_EXHAUSTED", now);
                outboxRepository.saveAndFlush(candidate);
                if (task != null) {
                    boolean taskWasActive = task.getStatus() == AgentTask.Status.RUNNING
                            || task.getStatus() == AgentTask.Status.QUEUED
                            || task.getStatus() == AgentTask.Status.WAITING_APPROVAL;
                    if (taskWasActive) {
                        task.fail(latestRun == null ? null : latestRun.getId(), "AGENT_RETRY_EXHAUSTED", now);
                        taskRepository.saveAndFlush(task);
                        auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(),
                                "AGENT_TASK_FAILED", RESOURCE_TASK, task.getId().toString(),
                                AiAudit.metadata(
                                        "runId", latestRun == null ? null : latestRun.getId().toString(),
                                        "attempt", candidate.getAttempts(),
                                        "errorCode", "AGENT_RETRY_EXHAUSTED", "trigger", "SYSTEM"));
                    }
                    auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(),
                            "AGENT_RETRY_EXHAUSTED", RESOURCE_TASK, task.getId().toString(),
                            AiAudit.metadata("attempts", candidate.getAttempts(), "trigger", "SYSTEM"));
                }
                count++;
            }
            return count;
        });
        return recovered == null ? 0 : recovered;
    }

    // ------------------------------------------------------------ helpers

    private List<AgentRuntimeClient.ToolSpec> runtimeTools(AgentVersion version, UUID workspaceId) {
        List<AgentRuntimeClient.ToolSpec> tools = new ArrayList<>();
        for (AgentVersionTool relation : agentVersionToolRepository
                .findByAgentVersionIdAndWorkspaceId(version.getId(), workspaceId)) {
            AgentTool tool = agentToolRepository.findById(relation.getToolId()).orElse(null);
            if (tool == null || tool.getStatus() != AgentTool.Status.ACTIVE) {
                continue;
            }
            String operationClass = null;
            if (tool.getSideEffect() == AgentTool.SideEffect.READ) {
                operationClass = "READ";
            } else if (tool.getRiskLevel() == AgentTool.RiskLevel.MEDIUM) {
                operationClass = "PREPARE";
            } else if (tool.getRiskLevel() == AgentTool.RiskLevel.LOW) {
                operationClass = "LOW_RISK_WRITE";
            }
            // HIGH risk write tools are never run-safe (P0-05): not sent to the runtime.
            if (operationClass != null) {
                tools.add(new AgentRuntimeClient.ToolSpec(tool.getCode(), operationClass));
            }
        }
        return tools;
    }

    private String renderPrompt(PromptVersion prompt, Map<String, Object> input) {
        if (prompt == null) {
            return null;
        }
        String rendered = prompt.getContent();
        List<Map<String, Object>> variables = prompt.getVariables();
        if (variables == null || input == null) {
            return rendered;
        }
        for (Map<String, Object> variable : variables) {
            Object nameValue = variable == null ? null : variable.get("name");
            if (!(nameValue instanceof String name)) {
                continue;
            }
            Object value = input.get(name);
            if (value == null) {
                continue;
            }
            Pattern pattern = Pattern.compile("\\{\\{\\s*" + Pattern.quote(name) + "\\s*}}");
            rendered = pattern.matcher(rendered).replaceAll(Matcher.quoteReplacement(String.valueOf(value)));
        }
        return rendered;
    }

    private Duration backoff(int attempt) {
        long baseMs = Math.max(0L, properties.getBackoffBase().toMillis());
        long capMs = Math.max(baseMs, properties.getBackoffCap().toMillis());
        int exponent = Math.max(0, Math.min(20, Math.max(0, attempt - 1)));
        long delay = baseMs == 0L ? 0L : Math.min(capMs, baseMs * (1L << exponent));
        return Duration.ofMillis(delay);
    }

    private record ClaimedEvent(
            UUID id,
            UUID workspaceId,
            UUID taskId,
            UUID runId,
            AgentTaskOutbox.EventType eventType
    ) {
    }

    private record DispatchPlan(UUID runId, AgentRuntimeClient.RunStartCommand command) {
    }
}
