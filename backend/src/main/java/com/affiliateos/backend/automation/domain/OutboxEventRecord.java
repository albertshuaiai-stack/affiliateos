package com.affiliateos.backend.automation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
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
@Table(name = "outbox_events")
public class OutboxEventRecord {

    private static final int MAX_ERROR_CODE = 60;
    private static final int MAX_ERROR_SUMMARY = 500;

    @Id
    private UUID id;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "aggregate_type", nullable = false, length = 60)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, length = 120)
    private String aggregateId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> payload = new LinkedHashMap<>();

    @Column(name = "dedupe_key", length = 200)
    private String dedupeKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OutboxEventStatus status = OutboxEventStatus.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "available_at", nullable = false)
    private Instant availableAt;

    @Column(name = "locked_by", length = 80)
    private String lockedBy;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_error_code", length = 60)
    private String lastErrorCode;

    @Column(name = "last_error_summary", length = 500)
    private String lastErrorSummary;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected OutboxEventRecord() {
    }

    public void markProcessing(String workerId, Instant now, Duration lease) {
        if (status != OutboxEventStatus.PENDING && status != OutboxEventStatus.FAILED) {
            throw new IllegalStateException("Outbox event cannot be claimed in status " + status);
        }
        this.status = OutboxEventStatus.PROCESSING;
        this.attempts = attempts + 1;
        this.lockedBy = Objects.requireNonNull(workerId, "workerId cannot be null");
        this.lockedUntil = now.plus(lease);
        this.availableAt = now;
    }

    public void markDone(Instant now) {
        this.status = OutboxEventStatus.DONE;
        this.processedAt = now;
        this.lockedBy = null;
        this.lockedUntil = null;
        this.lastErrorCode = null;
        this.lastErrorSummary = null;
    }

    public void markRetryOrDead(
            String errorCode,
            String errorSummary,
            Instant now,
            Duration backoff,
            int maxAttempts
    ) {
        this.lockedBy = null;
        this.lockedUntil = null;
        this.lastErrorCode = truncate(errorCode, MAX_ERROR_CODE);
        this.lastErrorSummary = truncate(errorSummary, MAX_ERROR_SUMMARY);
        if (attempts >= maxAttempts) {
            this.status = OutboxEventStatus.DEAD;
        } else {
            this.status = OutboxEventStatus.FAILED;
            this.availableAt = now.plus(backoff);
        }
    }

    public void recoverExpired(
            String errorCode,
            String errorSummary,
            Instant now,
            Duration backoff,
            int maxAttempts
    ) {
        this.lockedBy = null;
        this.lockedUntil = null;
        this.lastErrorCode = truncate(errorCode, MAX_ERROR_CODE);
        this.lastErrorSummary = truncate(errorSummary, MAX_ERROR_SUMMARY);
        if (attempts >= maxAttempts) {
            this.status = OutboxEventStatus.DEAD;
        } else {
            this.status = OutboxEventStatus.FAILED;
            this.availableAt = now.plus(backoff);
        }
    }

    public void extendLease(String workerId, Instant lockedUntil) {
        if (status == OutboxEventStatus.PROCESSING && Objects.equals(lockedBy, workerId)) {
            this.lockedUntil = lockedUntil;
        }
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

    public String getEventType() {
        return eventType;
    }

    public String getAggregateType() {
        return aggregateType;
    }

    public String getAggregateId() {
        return aggregateId;
    }

    public Map<String, Object> getPayload() {
        return payload == null ? null : new LinkedHashMap<>(payload);
    }

    public String getDedupeKey() {
        return dedupeKey;
    }

    public OutboxEventStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getAvailableAt() {
        return availableAt;
    }

    public String getLockedBy() {
        return lockedBy;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public String getLastErrorCode() {
        return lastErrorCode;
    }

    public String getLastErrorSummary() {
        return lastErrorSummary;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
