package com.affiliateos.backend.tracking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_runs")
public class ReconciliationRun {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "window_from", nullable = false)
    private LocalDate windowFrom;

    @Column(name = "window_to", nullable = false)
    private LocalDate windowTo;

    @Column(name = "as_of", nullable = false)
    private Instant asOf;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger", nullable = false, length = 20)
    private ReconciliationTrigger trigger;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReconciliationRunStatus status = ReconciliationRunStatus.RUNNING;

    @Column(name = "cell_count", nullable = false)
    private int cellCount;

    @Column(name = "flagged_count", nullable = false)
    private int flaggedCount;

    @Column(name = "error_summary", length = 500)
    private String errorSummary;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected ReconciliationRun() {
    }

    public static ReconciliationRun start(
            UUID workspaceId,
            LocalDate windowFrom,
            LocalDate windowTo,
            Instant asOf,
            ReconciliationTrigger trigger,
            Instant startedAt
    ) {
        ReconciliationRun run = new ReconciliationRun();
        run.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        run.windowFrom = Objects.requireNonNull(windowFrom, "windowFrom cannot be null");
        run.windowTo = Objects.requireNonNull(windowTo, "windowTo cannot be null");
        if (windowFrom.isAfter(windowTo)) {
            throw new IllegalArgumentException("windowFrom must not be after windowTo");
        }
        run.asOf = Objects.requireNonNull(asOf, "asOf cannot be null");
        run.trigger = trigger == null ? ReconciliationTrigger.MANUAL : trigger;
        run.status = ReconciliationRunStatus.RUNNING;
        run.startedAt = startedAt == null ? Instant.now() : startedAt;
        return run;
    }

    public void complete(int cellCount, int flaggedCount, Instant finishedAt) {
        if (status != ReconciliationRunStatus.RUNNING) {
            throw new IllegalStateException("Reconciliation run is not running");
        }
        if (cellCount < 0 || flaggedCount < 0) {
            throw new IllegalArgumentException("counts must not be negative");
        }
        this.status = ReconciliationRunStatus.SUCCEEDED;
        this.cellCount = cellCount;
        this.flaggedCount = flaggedCount;
        this.finishedAt = finishedAt == null ? Instant.now() : finishedAt;
    }

    public void fail(String errorSummary, Instant finishedAt) {
        if (status != ReconciliationRunStatus.RUNNING) {
            throw new IllegalStateException("Reconciliation run is not running");
        }
        this.status = ReconciliationRunStatus.FAILED;
        this.errorSummary = errorSummary == null || errorSummary.isBlank() ? null
                : (errorSummary.length() > 500 ? errorSummary.substring(0, 500) : errorSummary);
        this.finishedAt = finishedAt == null ? Instant.now() : finishedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public LocalDate getWindowFrom() {
        return windowFrom;
    }

    public LocalDate getWindowTo() {
        return windowTo;
    }

    public Instant getAsOf() {
        return asOf;
    }

    public ReconciliationTrigger getTrigger() {
        return trigger;
    }

    public ReconciliationRunStatus getStatus() {
        return status;
    }

    public int getCellCount() {
        return cellCount;
    }

    public int getFlaggedCount() {
        return flaggedCount;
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
}
