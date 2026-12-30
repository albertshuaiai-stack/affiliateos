package com.affiliateos.backend.analytics.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Async CSV export job (4.10 §3.3.6). file_ref is an internal relative path
 * in the ExportFileStore and is never returned to clients. QUEUED -> RUNNING
 * -> SUCCEEDED | FAILED; SUCCEEDED -> EXPIRED (worker cleanup after
 * expires_at, expires_at = finished_at + 7 days by default).
 */
@Entity
@Table(name = "export_jobs")
public class ExportJob {

    private static final int MAX_PARAMS_BYTES = 4096;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "requested_by", nullable = false, updatable = false)
    private UUID requestedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "report_type", nullable = false, length = 40)
    private ExportReportType reportType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> params = new LinkedHashMap<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ExportJobStatus status = ExportJobStatus.QUEUED;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "file_store", length = 20)
    private String fileStore;

    @Column(name = "file_ref", length = 500)
    private String fileRef;

    @Column(name = "file_size_bytes")
    private Long fileSizeBytes;

    @Column(name = "row_count")
    private Integer rowCount;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "downloaded_count", nullable = false)
    private int downloadedCount;

    protected ExportJob() {
    }

    public static ExportJob queued(
            UUID workspaceId,
            UUID requestedBy,
            ExportReportType reportType,
            Map<String, Object> params,
            String idempotencyKey,
            Instant now
    ) {
        Objects.requireNonNull(workspaceId, "workspaceId");
        Objects.requireNonNull(requestedBy, "requestedBy");
        Objects.requireNonNull(reportType, "reportType");
        if (params == null || params.isEmpty()) {
            throw new IllegalArgumentException("params are required");
        }
        ExportJob job = new ExportJob();
        job.workspaceId = workspaceId;
        job.requestedBy = requestedBy;
        job.reportType = reportType;
        job.params = new LinkedHashMap<>(params);
        job.status = ExportJobStatus.QUEUED;
        job.idempotencyKey = idempotencyKey;
        job.createdAt = Objects.requireNonNull(now, "now");
        return job;
    }

    public void markRunning(Instant now) {
        transition(ExportJobStatus.RUNNING, now);
        this.startedAt = now;
    }

    public void markSucceeded(
            String fileStore,
            String fileRef,
            long fileSizeBytes,
            int rowCount,
            Instant expiresAt,
            Instant now
    ) {
        if (status != ExportJobStatus.RUNNING) {
            throw new IllegalStateException("Only a RUNNING export job can succeed");
        }
        if (fileStore == null || fileStore.isBlank() || fileRef == null || fileRef.isBlank()) {
            throw new IllegalArgumentException("file location is required");
        }
        if (fileSizeBytes < 0 || rowCount < 0) {
            throw new IllegalArgumentException("counters must not be negative");
        }
        Objects.requireNonNull(expiresAt, "expiresAt");
        Objects.requireNonNull(now, "now");
        if (expiresAt.isBefore(now)) {
            throw new IllegalArgumentException("expiresAt must not be before now");
        }
        this.status = ExportJobStatus.SUCCEEDED;
        this.fileStore = fileStore;
        this.fileRef = fileRef;
        this.fileSizeBytes = fileSizeBytes;
        this.rowCount = rowCount;
        this.expiresAt = expiresAt;
        this.finishedAt = now;
    }

    public void markFailed(String errorCode, String errorMessage, Instant now) {
        if (status != ExportJobStatus.QUEUED && status != ExportJobStatus.RUNNING) {
            throw new IllegalStateException("Only an active export job can fail");
        }
        this.status = ExportJobStatus.FAILED;
        this.errorCode = truncate(errorCode, 60);
        this.errorMessage = truncate(errorMessage, 500);
        this.finishedAt = Objects.requireNonNull(now, "now");
    }

    public void markExpired(Instant now) {
        if (status != ExportJobStatus.SUCCEEDED) {
            throw new IllegalStateException("Only a SUCCEEDED export job can expire");
        }
        this.status = ExportJobStatus.EXPIRED;
        Objects.requireNonNull(now, "now");
    }

    public void incrementDownloaded() {
        this.downloadedCount = downloadedCount + 1;
    }

    private void transition(ExportJobStatus next, Instant now) {
        if (!status.allowedNext().contains(next)) {
            throw new IllegalStateException("Invalid export job transition " + status + " -> " + next);
        }
        this.status = next;
        Objects.requireNonNull(now, "now");
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    public static int maxParamsBytes() {
        return MAX_PARAMS_BYTES;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getRequestedBy() {
        return requestedBy;
    }

    public ExportReportType getReportType() {
        return reportType;
    }

    public Map<String, Object> getParams() {
        return params == null ? Map.of() : Map.copyOf(params);
    }

    public ExportJobStatus getStatus() {
        return status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getFileStore() {
        return fileStore;
    }

    public String getFileRef() {
        return fileRef;
    }

    public Long getFileSizeBytes() {
        return fileSizeBytes;
    }

    public Integer getRowCount() {
        return rowCount;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public int getDownloadedCount() {
        return downloadedCount;
    }
}
