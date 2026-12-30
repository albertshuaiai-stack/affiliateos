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

/**
 * Idempotent Google Ads metrics push batch: same (workspace, account, batchId)
 * returns the previous result; rows are immutable.
 */
@Entity
@Table(name = "google_ads_metric_batches")
public class GoogleAdsMetricBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "traffic_source_account_id", nullable = false, updatable = false)
    private UUID trafficSourceAccountId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "row_count", nullable = false)
    private int rowCount;

    @Column(name = "accepted_count", nullable = false)
    private int acceptedCount;

    @Column(name = "rejected_count", nullable = false)
    private int rejectedCount;

    @Column(name = "rows_expected")
    private Integer rowsExpected;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private MetricBatchStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "batch_kind", nullable = false, length = 20)
    private MetricBatchKind batchKind = MetricBatchKind.PUSH;

    @Column(name = "report_date_from")
    private LocalDate reportDateFrom;

    @Column(name = "report_date_to")
    private LocalDate reportDateTo;

    @Column(name = "error_summary", length = 500)
    private String errorSummary;

    @Column(name = "raw_hash", length = 64)
    private String rawHash;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    protected GoogleAdsMetricBatch() {
    }

    public static GoogleAdsMetricBatch create(
            UUID workspaceId,
            UUID trafficSourceAccountId,
            UUID batchId,
            int rowCount,
            int acceptedCount,
            int rejectedCount,
            Integer rowsExpected,
            MetricBatchStatus status,
            MetricBatchKind batchKind,
            LocalDate reportDateFrom,
            LocalDate reportDateTo,
            String errorSummary,
            String rawHash,
            Instant receivedAt
    ) {
        GoogleAdsMetricBatch batch = new GoogleAdsMetricBatch();
        batch.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        batch.trafficSourceAccountId = Objects.requireNonNull(trafficSourceAccountId, "trafficSourceAccountId cannot be null");
        batch.batchId = Objects.requireNonNull(batchId, "batchId cannot be null");
        if (rowCount < 0 || acceptedCount < 0 || rejectedCount < 0 || (rowsExpected != null && rowsExpected < 0)) {
            throw new IllegalArgumentException("batch counts must not be negative");
        }
        if (acceptedCount + rejectedCount > rowCount) {
            throw new IllegalArgumentException("accepted + rejected must not exceed rowCount");
        }
        batch.rowCount = rowCount;
        batch.acceptedCount = acceptedCount;
        batch.rejectedCount = rejectedCount;
        batch.rowsExpected = rowsExpected;
        batch.status = Objects.requireNonNull(status, "status cannot be null");
        batch.batchKind = batchKind == null ? MetricBatchKind.PUSH : batchKind;
        if (reportDateFrom != null && reportDateTo != null && reportDateFrom.isAfter(reportDateTo)) {
            throw new IllegalArgumentException("reportDateFrom must not be after reportDateTo");
        }
        batch.reportDateFrom = reportDateFrom;
        batch.reportDateTo = reportDateTo;
        batch.errorSummary = errorSummary == null || errorSummary.isBlank() ? null : truncate(errorSummary, 500);
        if (rawHash != null && !rawHash.isBlank() && !rawHash.matches("^[0-9a-f]{64}$")) {
            throw new IllegalArgumentException("rawHash must be a 64-character lowercase hex digest");
        }
        batch.rawHash = rawHash == null || rawHash.isBlank() ? null : rawHash;
        batch.receivedAt = receivedAt == null ? Instant.now() : receivedAt;
        return batch;
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getTrafficSourceAccountId() {
        return trafficSourceAccountId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public int getRowCount() {
        return rowCount;
    }

    public int getAcceptedCount() {
        return acceptedCount;
    }

    public int getRejectedCount() {
        return rejectedCount;
    }

    public Integer getRowsExpected() {
        return rowsExpected;
    }

    public MetricBatchStatus getStatus() {
        return status;
    }

    public MetricBatchKind getBatchKind() {
        return batchKind;
    }

    public LocalDate getReportDateFrom() {
        return reportDateFrom;
    }

    public LocalDate getReportDateTo() {
        return reportDateTo;
    }

    public String getErrorSummary() {
        return errorSummary;
    }

    public String getRawHash() {
        return rawHash;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
