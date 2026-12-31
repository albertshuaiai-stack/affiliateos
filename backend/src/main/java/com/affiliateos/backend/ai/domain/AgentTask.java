package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Agent task (4.8 §3.3.6). State machine (4.8 §2.4):
 * QUEUED -> RUNNING -> WAITING_APPROVAL -> ... -> SUCCEEDED/FAILED/CANCELLED/TIMED_OUT,
 * with PAUSED reachable from QUEUED/RUNNING and resumable to QUEUED.
 */
@Entity
@Table(name = "agent_tasks")
public class AgentTask {

    public enum Status {
        QUEUED, RUNNING, WAITING_APPROVAL, PAUSED, SUCCEEDED, FAILED, CANCELLED, TIMED_OUT
    }

    public enum TriggerSource {
        MANUAL, CONTENT, AUTOMATION, OPTIMIZATION, OTHER
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "agent_id", nullable = false, updatable = false)
    private UUID agentId;

    @Column(name = "agent_version_id", nullable = false, updatable = false)
    private UUID agentVersionId;

    @Column(length = 200)
    private String title;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> input = new LinkedHashMap<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> context = new LinkedHashMap<>();

    @Column(name = "input_hash", nullable = false, length = 64, updatable = false)
    private String inputHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.QUEUED;

    @Column(nullable = false)
    private short priority;

    @Column(name = "requested_by", nullable = false, updatable = false)
    private UUID requestedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_source", nullable = false, length = 20)
    private TriggerSource triggerSource = TriggerSource.MANUAL;

    @Column(name = "idempotency_key", length = 128, updatable = false)
    private String idempotencyKey;

    @Column(name = "timeout_seconds")
    private Integer timeoutSeconds;

    @Column(name = "max_tokens")
    private Long maxTokens;

    @Column(name = "max_cost")
    private BigDecimal maxCost;

    @Column(name = "final_run_id")
    private UUID finalRunId;

    @Column(name = "failure_code", length = 60)
    private String failureCode;

    @Column(name = "cancelled_by")
    private UUID cancelledBy;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AgentTask() {
    }

    public static AgentTask create(
            UUID workspaceId,
            UUID agentId,
            UUID agentVersionId,
            String title,
            Map<String, Object> input,
            Map<String, Object> context,
            String inputHash,
            UUID requestedBy,
            TriggerSource triggerSource,
            String idempotencyKey,
            Integer timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            int priority,
            Instant now
    ) {
        AgentTask task = new AgentTask();
        task.workspaceId = DomainChecks.requireId(workspaceId, "workspaceId");
        task.agentId = DomainChecks.requireId(agentId, "agentId");
        task.agentVersionId = DomainChecks.requireId(agentVersionId, "agentVersionId");
        task.title = DomainChecks.optionalText(title, 200, "title");
        task.input = input == null ? new LinkedHashMap<>() : new LinkedHashMap<>(input);
        task.context = context == null ? new LinkedHashMap<>() : new LinkedHashMap<>(context);
        task.inputHash = DomainChecks.requireHex64(inputHash, "inputHash");
        task.status = Status.QUEUED;
        task.priority = (short) DomainChecks.requireRange(priority, -10, 10, "priority");
        task.requestedBy = DomainChecks.requireId(requestedBy, "requestedBy");
        task.triggerSource = triggerSource == null ? TriggerSource.MANUAL : triggerSource;
        if (idempotencyKey != null && (idempotencyKey.isEmpty() || idempotencyKey.length() > 128)) {
            throw new IllegalArgumentException("idempotencyKey must be 1..128 characters");
        }
        task.idempotencyKey = idempotencyKey;
        if (timeoutSeconds != null) {
            task.timeoutSeconds = DomainChecks.requireRange(timeoutSeconds, 30, 3600, "timeoutSeconds");
        }
        if (maxTokens != null && maxTokens <= 0) {
            throw new IllegalArgumentException("maxTokens must be > 0");
        }
        task.maxTokens = maxTokens;
        task.maxCost = DomainChecks.requireNonNegative(maxCost, "maxCost");
        task.createdAt = now;
        task.updatedAt = now;
        return task;
    }

    public void markRunning(Instant now) {
        requireStatus(Status.QUEUED, "start");
        this.status = Status.RUNNING;
        if (startedAt == null) {
            startedAt = now;
        }
        this.updatedAt = now;
    }

    public void waitForApproval(Instant now) {
        requireStatus(Status.RUNNING, "wait for approval");
        this.status = Status.WAITING_APPROVAL;
        this.updatedAt = now;
    }

    /** Record the latest run attempt on the task (final_run_id = last run). */
    public void attachRun(UUID runId, Instant now) {
        this.finalRunId = DomainChecks.requireId(runId, "runId");
        this.updatedAt = now;
    }

    /**
     * Dispatcher failure (4.8.3): RUNNING -> QUEUED so a new run attempt can be
     * dispatched by the retry outbox event. Already-executed side effects are
     * never rolled back (cooperative semantics).
     */
    public void requeue(Instant now) {
        requireStatus(Status.RUNNING, "be requeued after a dispatch failure");
        this.status = Status.QUEUED;
        this.updatedAt = now;
    }

    public void resumeFromApproval(Instant now) {
        requireStatus(Status.WAITING_APPROVAL, "resume from approval");
        this.status = Status.RUNNING;
        this.updatedAt = now;
    }

    public void pause(Instant now) {
        if (status != Status.QUEUED && status != Status.RUNNING) {
            throw new IllegalStateException("Task cannot be paused in status " + status);
        }
        this.status = Status.PAUSED;
        this.updatedAt = now;
    }

    /** Resume a PAUSED task into QUEUED so the outbox worker can dispatch it again. */
    public void resume(Instant now) {
        requireStatus(Status.PAUSED, "resume");
        this.status = Status.QUEUED;
        this.updatedAt = now;
    }

    public void cancel(UUID cancelledBy, Instant now) {
        if (status == Status.CANCELLED) {
            return;
        }
        if (status == Status.SUCCEEDED || status == Status.FAILED || status == Status.TIMED_OUT) {
            throw new IllegalStateException("Task is already terminal in status " + status);
        }
        this.status = Status.CANCELLED;
        this.cancelledBy = cancelledBy;
        this.finishedAt = now;
        this.updatedAt = now;
    }

    public void succeed(UUID runId, Instant now) {
        unlessTerminal("succeed");
        this.status = Status.SUCCEEDED;
        this.finalRunId = runId;
        this.finishedAt = now;
        this.updatedAt = now;
    }

    public void fail(UUID runId, String failureCode, Instant now) {
        unlessTerminal("fail");
        this.status = Status.FAILED;
        this.finalRunId = runId;
        this.failureCode = DomainChecks.optionalText(failureCode, 60, "failureCode");
        this.finishedAt = now;
        this.updatedAt = now;
    }

    public void timeOut(UUID runId, Instant now) {
        unlessTerminal("time out");
        this.status = Status.TIMED_OUT;
        this.finalRunId = runId;
        this.failureCode = "TIMEOUT";
        this.finishedAt = now;
        this.updatedAt = now;
    }

    /** Retry: only FAILED / TIMED_OUT tasks may go back to QUEUED (new run attempt is created separately). */
    public void retry(Instant now) {
        if (status != Status.FAILED && status != Status.TIMED_OUT) {
            throw new IllegalStateException("Only FAILED or TIMED_OUT tasks can be retried, was " + status);
        }
        this.status = Status.QUEUED;
        this.failureCode = null;
        this.finishedAt = null;
        this.finalRunId = null;
        this.updatedAt = now;
    }

    public boolean isTerminal() {
        return status == Status.SUCCEEDED || status == Status.FAILED
                || status == Status.CANCELLED || status == Status.TIMED_OUT;
    }

    private void unlessTerminal(String action) {
        if (isTerminal()) {
            throw new IllegalStateException("Terminal task cannot " + action + " in status " + status);
        }
    }

    private void requireStatus(Status expected, String action) {
        if (status != expected) {
            throw new IllegalStateException("Task cannot " + action + " in status " + status);
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public UUID getAgentVersionId() {
        return agentVersionId;
    }

    public String getTitle() {
        return title;
    }

    public Map<String, Object> getInput() {
        return input == null ? null : new LinkedHashMap<>(input);
    }

    public Map<String, Object> getContext() {
        return context == null ? null : new LinkedHashMap<>(context);
    }

    public String getInputHash() {
        return inputHash;
    }

    public Status getStatus() {
        return status;
    }

    public int getPriority() {
        return priority;
    }

    public UUID getRequestedBy() {
        return requestedBy;
    }

    public TriggerSource getTriggerSource() {
        return triggerSource;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Integer getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public Long getMaxTokens() {
        return maxTokens;
    }

    public BigDecimal getMaxCost() {
        return maxCost;
    }

    public UUID getFinalRunId() {
        return finalRunId;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public UUID getCancelledBy() {
        return cancelledBy;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
