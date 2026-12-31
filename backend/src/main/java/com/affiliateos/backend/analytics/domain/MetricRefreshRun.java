package com.affiliateos.backend.analytics.domain;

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

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Refresh run (4.10 §3.3.4). One active (QUEUED/RUNNING) run per workspace is
 * enforced by the partial unique index uk_metric_refresh_runs_active.
 * Transitions: QUEUED -> RUNNING -> SUCCEEDED | PARTIAL | FAILED; QUEUED ->
 * FAILED. Terminal states are final; a retry is a new run.
 */
@Entity
@Table(name = "metric_refresh_runs")
public class MetricRefreshRun {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 30)
    private RefreshTriggerType triggerType;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_scope", nullable = false, length = 20)
    private RefreshSourceScope sourceScope = RefreshSourceScope.ALL;

    @Column(name = "window_from", nullable = false)
    private LocalDate windowFrom;

    @Column(name = "window_to", nullable = false)
    private LocalDate windowTo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RefreshRunStatus status = RefreshRunStatus.QUEUED;

    @Column(name = "formula_version", nullable = false, length = 20)
    private String formulaVersion;

    @Column(name = "requested_by")
    private UUID requestedBy;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "days_total", nullable = false)
    private int daysTotal;

    @Column(name = "days_succeeded", nullable = false)
    private int daysSucceeded;

    @Column(name = "days_failed", nullable = false)
    private int daysFailed;

    @Column(name = "rows_written", nullable = false)
    private long rowsWritten;

    @Column(name = "error_summary", length = 500)
    private String errorSummary;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MetricRefreshRun() {
    }

    public static MetricRefreshRun queued(
            UUID workspaceId,
            RefreshTriggerType triggerType,
            RefreshSourceScope sourceScope,
            LocalDate windowFrom,
            LocalDate windowTo,
            String formulaVersion,
            UUID requestedBy,
            String idempotencyKey,
            Instant now
    ) {
        Objects.requireNonNull(workspaceId, "workspaceId");
        Objects.requireNonNull(triggerType, "triggerType");
        Objects.requireNonNull(sourceScope, "sourceScope");
        Objects.requireNonNull(windowFrom, "windowFrom");
        Objects.requireNonNull(windowTo, "windowTo");
        if (windowFrom.isAfter(windowTo)) {
            throw new IllegalArgumentException("windowFrom must not be after windowTo");
        }
        if (formulaVersion == null || formulaVersion.isBlank()) {
            throw new IllegalArgumentException("formulaVersion is required");
        }
        if (idempotencyKey != null && (idempotencyKey.isBlank() || idempotencyKey.length() > 128)) {
            throw new IllegalArgumentException("idempotencyKey is invalid");
        }
        MetricRefreshRun run = new MetricRefreshRun();
        run.workspaceId = workspaceId;
        run.triggerType = triggerType;
        run.sourceScope = sourceScope;
        run.windowFrom = windowFrom;
        run.windowTo = windowTo;
        run.status = RefreshRunStatus.QUEUED;
        run.formulaVersion = formulaVersion;
        run.requestedBy = requestedBy;
        run.idempotencyKey = idempotencyKey;
        run.createdAt = Objects.requireNonNull(now, "now");
        run.updatedAt = now;
        return run;
    }

    public void markRunning(Instant now) {
        transition(RefreshRunStatus.RUNNING, now);
        this.startedAt = now;
    }

    public void complete(int totalDays, int succeededDays, int failedDays, long rows, String summary, Instant now) {
        if (status != RefreshRunStatus.RUNNING) {
            throw new IllegalStateException("Only a RUNNING refresh run can be completed");
        }
        if (totalDays < 0 || succeededDays < 0 || failedDays < 0 || succeededDays + failedDays != totalDays) {
            throw new IllegalArgumentException("Invalid day counters");
        }
        RefreshRunStatus next = failedDays == 0
                ? RefreshRunStatus.SUCCEEDED
                : (succeededDays > 0 ? RefreshRunStatus.PARTIAL : RefreshRunStatus.FAILED);
        if (!status.allowedNext().contains(next)) {
            throw new IllegalStateException("Invalid refresh run transition to " + next);
        }
        this.status = next;
        this.daysTotal = totalDays;
        this.daysSucceeded = succeededDays;
        this.daysFailed = failedDays;
        this.rowsWritten = Math.max(0, rows);
        this.errorSummary = truncate(summary, 500);
        this.finishedAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    public void fail(String summary, Instant now) {
        if (status != RefreshRunStatus.RUNNING && status != RefreshRunStatus.QUEUED) {
            throw new IllegalStateException("Only an active refresh run can fail");
        }
        this.status = RefreshRunStatus.FAILED;
        this.errorSummary = truncate(summary, 500);
        this.finishedAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    private void transition(RefreshRunStatus next, Instant now) {
        if (!status.allowedNext().contains(next)) {
            throw new IllegalStateException("Invalid refresh run transition " + status + " -> " + next);
        }
        this.status = next;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = createdAt;
        }
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = updatedAt == null ? Instant.now() : updatedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public RefreshTriggerType getTriggerType() {
        return triggerType;
    }

    public RefreshSourceScope getSourceScope() {
        return sourceScope;
    }

    public LocalDate getWindowFrom() {
        return windowFrom;
    }

    public LocalDate getWindowTo() {
        return windowTo;
    }

    public RefreshRunStatus getStatus() {
        return status;
    }

    public String getFormulaVersion() {
        return formulaVersion;
    }

    public UUID getRequestedBy() {
        return requestedBy;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public int getDaysTotal() {
        return daysTotal;
    }

    public int getDaysSucceeded() {
        return daysSucceeded;
    }

    public int getDaysFailed() {
        return daysFailed;
    }

    public long getRowsWritten() {
        return rowsWritten;
    }

    public String getErrorSummary() {
        return errorSummary;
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
