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

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "scheduled_jobs")
public class ScheduledJob {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "task_key", nullable = false, length = 100)
    private String taskKey;

    @Column(name = "task_type", nullable = false, length = 80)
    private String taskType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "task_config")
    private Map<String, Object> taskConfig;

    @Enumerated(EnumType.STRING)
    @Column(name = "job_kind", nullable = false, length = 20)
    private ScheduledJobKind jobKind;

    @Column(name = "cron_expression", length = 120)
    private String cronExpression;

    @Column(nullable = false, length = 64)
    private String timezone = "UTC";

    @Column(name = "run_at")
    private Instant runAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "misfire_policy", nullable = false, length = 20)
    private MisfirePolicy misfirePolicy = MisfirePolicy.SKIP;

    @Column(name = "catch_up_limit", nullable = false)
    private int catchUpLimit = 1;

    @Column(name = "next_run_at")
    private Instant nextRunAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ScheduledJobStatus status = ScheduledJobStatus.ACTIVE;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    @Column(name = "last_status", length = 20)
    private String lastStatus;

    @Column(name = "last_error_code", length = 60)
    private String lastErrorCode;

    @Column(name = "last_error_summary", length = 500)
    private String lastErrorSummary;

    @Column(name = "locked_by", length = 80)
    private String lockedBy;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ScheduledJob() {
    }

    public static ScheduledJob createCron(
            UUID workspaceId,
            String taskKey,
            String taskType,
            Map<String, Object> taskConfig,
            String cronExpression,
            String timezone,
            MisfirePolicy misfirePolicy,
            int catchUpLimit,
            Instant nextRunAt,
            UUID createdBy
    ) {
        ScheduledJob job = new ScheduledJob();
        job.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        job.taskKey = Objects.requireNonNull(taskKey, "taskKey cannot be null");
        job.taskType = Objects.requireNonNull(taskType, "taskType cannot be null");
        job.taskConfig = taskConfig == null ? null : new LinkedHashMap<>(taskConfig);
        job.jobKind = ScheduledJobKind.CRON;
        job.cronExpression = requireNonBlank(cronExpression, "cronExpression");
        job.timezone = requireNonBlank(timezone, "timezone");
        job.misfirePolicy = misfirePolicy == null ? MisfirePolicy.SKIP : misfirePolicy;
        job.catchUpLimit = catchUpLimit;
        job.nextRunAt = nextRunAt;
        job.createdBy = createdBy;
        job.status = ScheduledJobStatus.ACTIVE;
        return job;
    }

    public static ScheduledJob createOneOff(
            UUID workspaceId,
            String taskKey,
            String taskType,
            Map<String, Object> taskConfig,
            Instant runAt,
            UUID createdBy
    ) {
        ScheduledJob job = new ScheduledJob();
        job.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        job.taskKey = requireNonBlank(taskKey, "taskKey");
        job.taskType = requireNonBlank(taskType, "taskType");
        job.taskConfig = taskConfig == null ? null : new LinkedHashMap<>(taskConfig);
        job.jobKind = ScheduledJobKind.ONE_OFF;
        job.runAt = Objects.requireNonNull(runAt, "runAt cannot be null");
        job.misfirePolicy = MisfirePolicy.SKIP;
        job.createdBy = createdBy;
        job.status = ScheduledJobStatus.ACTIVE;
        return job;
    }

    public void advanceNextRun(Instant nextRunAt) {
        this.nextRunAt = nextRunAt;
    }

    public void recordRun(Instant runAt, String runStatus) {
        this.lastRunAt = runAt;
        this.lastStatus = runStatus;
    }

    public void recordError(String errorCode, String errorSummary) {
        this.lastErrorCode = truncate(errorCode, 60);
        this.lastErrorSummary = truncate(errorSummary, 500);
    }

    public void clearError() {
        this.lastErrorCode = null;
        this.lastErrorSummary = null;
    }

    public void markCompleted(Instant now) {
        this.status = ScheduledJobStatus.COMPLETED;
        this.nextRunAt = null;
    }

    public void markFailed(Instant now) {
        this.status = ScheduledJobStatus.FAILED;
        this.nextRunAt = null;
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

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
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

    public String getTaskKey() {
        return taskKey;
    }

    public String getTaskType() {
        return taskType;
    }

    public Map<String, Object> getTaskConfig() {
        return taskConfig == null ? null : new LinkedHashMap<>(taskConfig);
    }

    public ScheduledJobKind getJobKind() {
        return jobKind;
    }

    public String getCronExpression() {
        return cronExpression;
    }

    public String getTimezone() {
        return timezone;
    }

    public Instant getRunAt() {
        return runAt;
    }

    public MisfirePolicy getMisfirePolicy() {
        return misfirePolicy;
    }

    public int getCatchUpLimit() {
        return catchUpLimit;
    }

    public Instant getNextRunAt() {
        return nextRunAt;
    }

    public ScheduledJobStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getLastRunAt() {
        return lastRunAt;
    }

    public String getLastStatus() {
        return lastStatus;
    }

    public String getLastErrorCode() {
        return lastErrorCode;
    }

    public String getLastErrorSummary() {
        return lastErrorSummary;
    }

    public String getLockedBy() {
        return lockedBy;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
