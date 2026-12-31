package com.affiliateos.backend.ai.domain;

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

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 4.8-owned transactional outbox (X-08; not merged into 4.9 outbox_events).
 * PENDING -> CLAIMED -> DELIVERED / FAILED (retry) -> DEAD when attempts are exhausted.
 */
@Entity
@Table(name = "agent_task_outbox")
public class AgentTaskOutbox {

    public enum EventType {
        DISPATCH_RUN, CANCEL_RUN, PAUSE_RUN, RESUME_RUN, EXPIRE_APPROVAL
    }

    public enum Status {
        PENDING, CLAIMED, DELIVERED, FAILED, DEAD
    }

    public static final int DEFAULT_MAX_ATTEMPTS = 5;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "run_id")
    private UUID runId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 40, updatable = false)
    private EventType eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> payload = new LinkedHashMap<>();

    @Column(name = "dedupe_key", nullable = false, length = 64, updatable = false)
    private String dedupeKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = DEFAULT_MAX_ATTEMPTS;

    @Column(name = "available_at", nullable = false)
    private Instant availableAt;

    @Column(name = "claimed_by", length = 80)
    private String claimedBy;

    @Column(name = "claimed_at")
    private Instant claimedAt;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AgentTaskOutbox() {
    }

    public static AgentTaskOutbox create(
            UUID workspaceId,
            UUID taskId,
            UUID runId,
            EventType eventType,
            Map<String, Object> payload,
            String dedupeKey,
            Instant now
    ) {
        AgentTaskOutbox outbox = new AgentTaskOutbox();
        outbox.workspaceId = DomainChecks.requireId(workspaceId, "workspaceId");
        outbox.taskId = DomainChecks.requireId(taskId, "taskId");
        outbox.runId = runId;
        outbox.eventType = eventType == null ? EventType.DISPATCH_RUN : eventType;
        outbox.payload = payload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(payload);
        outbox.dedupeKey = DomainChecks.requireHex64(dedupeKey, "dedupeKey");
        outbox.status = Status.PENDING;
        outbox.attempts = 0;
        outbox.maxAttempts = DEFAULT_MAX_ATTEMPTS;
        outbox.availableAt = now;
        outbox.createdAt = now;
        outbox.updatedAt = now;
        return outbox;
    }

    /**
     * Claim for delivery. Claimable when (both inclusive, P1-2):
     *  - PENDING and now >= availableAt, or
     *  - CLAIMED and the lease has expired: now >= leaseExpiresAt, with attempts remaining.
     * The SQL claim query in AgentTaskOutboxRepository uses the exact same inclusive
     * comparisons (available_at <= :now / lease_expires_at <= :now), so the DB filter
     * and this domain guard can never disagree at the boundary. Callers pass a
     * microsecond-truncated `now` (PostgreSQL timestamptz precision).
     */
    public void claim(String workerId, Instant now, Duration lease) {
        boolean available = status == Status.PENDING && !availableAt.isAfter(now);
        boolean expiredLease = status == Status.CLAIMED
                && leaseExpiresAt != null && !leaseExpiresAt.isAfter(now)
                && attempts < maxAttempts;
        if (!available && !expiredLease) {
            throw new IllegalStateException("Outbox event cannot be claimed in status " + status);
        }
        if (workerId == null || workerId.isBlank() || workerId.length() > 80) {
            throw new IllegalArgumentException("workerId is invalid");
        }
        this.status = Status.CLAIMED;
        this.claimedBy = workerId;
        this.claimedAt = now;
        this.leaseExpiresAt = now.plus(lease);
        this.attempts = attempts + 1;
        this.updatedAt = now;
    }

    public void markDelivered(Instant now) {
        if (status != Status.CLAIMED) {
            throw new IllegalStateException("Outbox event cannot be delivered in status " + status);
        }
        this.status = Status.DELIVERED;
        this.claimedBy = null;
        this.leaseExpiresAt = null;
        this.availableAt = now;
        this.updatedAt = now;
    }

    /**
     * Force DEAD for a claimed event whose task has exhausted its dispatch
     * attempts (or a non-retryable dispatch failure).
     */
    public void markDead(String error, Instant now) {
        if (status != Status.CLAIMED) {
            throw new IllegalStateException("Outbox event cannot be marked dead in status " + status);
        }
        this.lastError = DomainChecks.optionalText(error, 500, "lastError");
        this.status = Status.DEAD;
        this.claimedBy = null;
        this.leaseExpiresAt = null;
        this.availableAt = now;
        this.updatedAt = now;
    }

    /** Failure: retry with backoff while attempts remain, otherwise DEAD. */
    public void markFailed(String error, Duration backoff, Instant now) {
        if (status != Status.CLAIMED) {
            throw new IllegalStateException("Outbox event cannot fail in status " + status);
        }
        this.lastError = DomainChecks.optionalText(error, 500, "lastError");
        this.claimedBy = null;
        this.leaseExpiresAt = null;
        this.updatedAt = now;
        if (attempts < maxAttempts) {
            this.status = Status.PENDING;
            this.availableAt = now.plus(backoff);
        } else {
            this.status = Status.DEAD;
            this.availableAt = now;
        }
    }

    public boolean isDead() {
        return status == Status.DEAD;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getTaskId() {
        return taskId;
    }

    public UUID getRunId() {
        return runId;
    }

    public EventType getEventType() {
        return eventType;
    }

    public Map<String, Object> getPayload() {
        return payload == null ? null : new LinkedHashMap<>(payload);
    }

    public String getDedupeKey() {
        return dedupeKey;
    }

    public Status getStatus() {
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

    public String getClaimedBy() {
        return claimedBy;
    }

    public Instant getClaimedAt() {
        return claimedAt;
    }

    public Instant getLeaseExpiresAt() {
        return leaseExpiresAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
