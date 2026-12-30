package com.affiliateos.backend.automation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "task_runs")
public class TaskRun {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "scheduled_job_id")
    private UUID scheduledJobId;

    @Column(name = "task_type", nullable = false, length = 80)
    private String taskType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TaskTrigger trigger;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TaskRunStatus status = TaskRunStatus.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 3;

    @Column(name = "available_at")
    private Instant availableAt;

    @Column(name = "deadline_at")
    private Instant deadlineAt;

    @Column(name = "idempotency_key", length = 200)
    private String idempotencyKey;

    @Column(name = "locked_by", length = 80)
    private String lockedBy;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "error_summary", length = 500)
    private String errorSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "output_summary")
    private Map<String, Object> outputSummary;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TaskRun() {
    }

    public static TaskRun createScheduled(
            UUID workspaceId,
            UUID scheduledJobId,
            String taskType,
            TaskTrigger trigger,
            int maxAttempts,
            String idempotencyKey,
            Instant now
    ) {
        TaskRun run = new TaskRun();
        run.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        run.scheduledJobId = scheduledJobId;
        run.taskType = Objects.requireNonNull(taskType, "taskType cannot be null");
        run.trigger = Objects.requireNonNull(trigger, "trigger cannot be null");
        run.maxAttempts = maxAttempts;
        run.idempotencyKey = idempotencyKey;
        run.status = TaskRunStatus.PENDING;
        run.attempts = 0;
        return run;
    }

    public void markClaimed(String workerId, Instant now, Duration lease, Instant deadlineAt) {
        if (status != TaskRunStatus.PENDING && status != TaskRunStatus.FAILED) {
            throw new IllegalStateException("Task run cannot be claimed in status " + status);
        }
        this.status = TaskRunStatus.RUNNING;
        this.attempts = attempts + 1;
        this.lockedBy = Objects.requireNonNull(workerId, "workerId cannot be null");
        this.lockedUntil = now.plus(lease);
        this.deadlineAt = deadlineAt;
        this.availableAt = null;
        if (this.startedAt == null) {
            this.startedAt = now;
        }
    }

    public void extendLease(String workerId, Instant lockedUntil) {
        if (status == TaskRunStatus.RUNNING && Objects.equals(lockedBy, workerId)) {
            this.lockedUntil = lockedUntil;
        }
    }

    public void markSucceeded(Map<String, Object> output, Instant now) {
        this.status = TaskRunStatus.SUCCEEDED;
        this.outputSummary = output == null ? null : new LinkedHashMap<>(output);
        this.finishedAt = now;
        this.lockedBy = null;
        this.lockedUntil = null;
        this.availableAt = null;
        this.errorCode = null;
        this.errorSummary = null;
    }

    public void markRetry(String newErrorCode, String newErrorSummary, Instant newAvailableAt) {
        this.status = TaskRunStatus.FAILED;
        this.errorCode = truncate(newErrorCode, 60);
        this.errorSummary = truncate(newErrorSummary, 500);
        this.availableAt = newAvailableAt;
        this.lockedBy = null;
        this.lockedUntil = null;
    }

    public void markDead(String newErrorCode, String newErrorSummary, Instant now) {
        this.status = TaskRunStatus.DEAD;
        this.errorCode = truncate(newErrorCode, 60);
        this.errorSummary = truncate(newErrorSummary, 500);
        this.finishedAt = now;
        this.lockedBy = null;
        this.lockedUntil = null;
        this.availableAt = null;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getScheduledJobId() {
        return scheduledJobId;
    }

    public String getTaskType() {
        return taskType;
    }

    public TaskTrigger getTrigger() {
        return trigger;
    }

    public TaskRunStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public Instant getAvailableAt() {
        return availableAt;
    }

    public Instant getDeadlineAt() {
        return deadlineAt;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getLockedBy() {
        return lockedBy;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorSummary() {
        return errorSummary;
    }

    public Map<String, Object> getOutputSummary() {
        return outputSummary == null ? null : new LinkedHashMap<>(outputSummary);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
