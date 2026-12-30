package com.affiliateos.backend.tracking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Account-level data freshness state (4.6 §15.5): FRESH / STALE / UNKNOWN /
 * DISCONNECTED. Freshness only describes whether data arrived, not completeness.
 */
@Entity
@Table(name = "data_sync_state")
public class DataSyncState {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "traffic_source", nullable = false, length = 40)
    private String trafficSource;

    @Column(name = "traffic_source_account_id", nullable = false, updatable = false)
    private UUID trafficSourceAccountId;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_success_at")
    private Instant lastSuccessAt;

    @Column(name = "last_push_batch_id")
    private UUID lastPushBatchId;

    @Column(name = "last_report_date")
    private LocalDate lastReportDate;

    @Column(name = "push_interval_seconds")
    private Integer pushIntervalSeconds;

    @Column(name = "stale_after_seconds")
    private Integer staleAfterSeconds;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SyncStatus status = SyncStatus.UNKNOWN;

    @Column(name = "status_changed_at")
    private Instant statusChangedAt;

    @Column(name = "consecutive_failures", nullable = false)
    private int consecutiveFailures;

    @Column(name = "last_error_category", length = 60)
    private String lastErrorCategory;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DataSyncState() {
    }

    public static DataSyncState create(
            UUID workspaceId,
            String trafficSource,
            UUID trafficSourceAccountId,
            Integer pushIntervalSeconds,
            Integer staleAfterSeconds,
            Instant now
    ) {
        DataSyncState state = new DataSyncState();
        state.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        state.trafficSource = cleanSource(trafficSource);
        state.trafficSourceAccountId = Objects.requireNonNull(trafficSourceAccountId,
                "trafficSourceAccountId cannot be null");
        state.pushIntervalSeconds = positiveOrNull(pushIntervalSeconds, "pushIntervalSeconds");
        state.staleAfterSeconds = positiveOrNull(staleAfterSeconds, "staleAfterSeconds");
        state.status = SyncStatus.UNKNOWN;
        state.consecutiveFailures = 0;
        state.updatedAt = now == null ? Instant.now() : now;
        return state;
    }

    public void recordSuccess(UUID batchId, LocalDate reportDate, Instant now) {
        Instant at = now == null ? Instant.now() : now;
        this.lastAttemptAt = at;
        this.lastSuccessAt = at;
        this.lastPushBatchId = batchId;
        if (reportDate != null && (this.lastReportDate == null || reportDate.isAfter(this.lastReportDate))) {
            this.lastReportDate = reportDate;
        }
        this.consecutiveFailures = 0;
        this.lastErrorCategory = null;
        this.updatedAt = at;
    }

    public void recordFailure(String errorCategory, Instant now) {
        Instant at = now == null ? Instant.now() : now;
        this.lastAttemptAt = at;
        this.consecutiveFailures = this.consecutiveFailures + 1;
        this.lastErrorCategory = errorCategory == null || errorCategory.isBlank() ? null
                : (errorCategory.length() > 60 ? errorCategory.substring(0, 60) : errorCategory.trim());
        this.updatedAt = at;
    }

    public void changeStatus(SyncStatus next, Instant now) {
        Objects.requireNonNull(next, "status cannot be null");
        if (next == status) {
            return;
        }
        this.status = next;
        this.statusChangedAt = now == null ? Instant.now() : now;
        this.updatedAt = this.statusChangedAt;
    }

    private static String cleanSource(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("trafficSource is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > 40) {
            throw new IllegalArgumentException("trafficSource exceeds 40 characters");
        }
        return trimmed;
    }

    private static Integer positiveOrNull(Integer value, String field) {
        if (value == null) {
            return null;
        }
        if (value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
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

    public String getTrafficSource() {
        return trafficSource;
    }

    public UUID getTrafficSourceAccountId() {
        return trafficSourceAccountId;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public Instant getLastSuccessAt() {
        return lastSuccessAt;
    }

    public UUID getLastPushBatchId() {
        return lastPushBatchId;
    }

    public LocalDate getLastReportDate() {
        return lastReportDate;
    }

    public Integer getPushIntervalSeconds() {
        return pushIntervalSeconds;
    }

    public Integer getStaleAfterSeconds() {
        return staleAfterSeconds;
    }

    public SyncStatus getStatus() {
        return status;
    }

    public Instant getStatusChangedAt() {
        return statusChangedAt;
    }

    public int getConsecutiveFailures() {
        return consecutiveFailures;
    }

    public String getLastErrorCategory() {
        return lastErrorCategory;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
