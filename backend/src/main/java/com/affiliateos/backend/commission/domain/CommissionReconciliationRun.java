package com.affiliateos.backend.commission.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "commission_reconciliation_runs")
public class CommissionReconciliationRun {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "run_type", length = 32)
    private CommissionReconRunType runType;

    @Column(name = "window_start")
    private LocalDate windowStart;

    @Column(name = "window_end")
    private LocalDate windowEnd;

    @Column(name = "period_start")
    private LocalDate periodStart;

    @Column(name = "period_end")
    private LocalDate periodEnd;

    @Column(name = "as_of")
    private Instant asOf;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32)
    private CommissionReconRunStatus status;

    @Column(name = "record_count")
    private int recordCount;

    @Column(name = "mismatch_count")
    private int mismatchCount;

    @Column(name = "error_summary")
    private String errorSummary;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "recorded_at")
    private Instant recordedAt;

    protected CommissionReconciliationRun() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public CommissionReconRunType getRunType() {
        return runType;
    }

    public LocalDate getWindowStart() {
        return windowStart;
    }

    public LocalDate getWindowEnd() {
        return windowEnd;
    }

    public LocalDate getPeriodStart() {
        return periodStart;
    }

    public LocalDate getPeriodEnd() {
        return periodEnd;
    }

    public Instant getAsOf() {
        return asOf;
    }

    public CommissionReconRunStatus getStatus() {
        return status;
    }

    public int getRecordCount() {
        return recordCount;
    }

    public int getMismatchCount() {
        return mismatchCount;
    }

    public String getErrorSummary() {
        return errorSummary;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
