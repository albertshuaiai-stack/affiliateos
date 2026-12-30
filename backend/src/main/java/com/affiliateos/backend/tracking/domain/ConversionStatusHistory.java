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
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only conversion status history. Same-status repeats are not written and
 * illegal transitions are not written (caller decides, per design §2.5).
 */
@Entity
@Table(name = "conversion_status_history")
public class ConversionStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "conversion_id", nullable = false, updatable = false)
    private UUID conversionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20)
    private ConversionStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private ConversionStatus toStatus;

    @Column(name = "source_webhook_event_id")
    private UUID sourceWebhookEventId;

    @Column(name = "reason", length = 200)
    private String reason;

    @Column(name = "occurred_at")
    private Instant occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ConversionStatusHistory() {
    }

    public static ConversionStatusHistory create(
            UUID workspaceId,
            UUID conversionId,
            ConversionStatus fromStatus,
            ConversionStatus toStatus,
            UUID sourceWebhookEventId,
            String reason,
            Instant occurredAt,
            Instant now
    ) {
        ConversionStatusHistory history = new ConversionStatusHistory();
        history.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        history.conversionId = Objects.requireNonNull(conversionId, "conversionId cannot be null");
        history.fromStatus = fromStatus;
        history.toStatus = Objects.requireNonNull(toStatus, "toStatus cannot be null");
        if (fromStatus != null && fromStatus == toStatus) {
            throw new IllegalArgumentException("same-status history must not be written");
        }
        history.sourceWebhookEventId = sourceWebhookEventId;
        if (reason != null && reason.length() > 200) {
            throw new IllegalArgumentException("reason exceeds 200 characters");
        }
        history.reason = reason == null || reason.isBlank() ? null : reason.trim();
        history.occurredAt = occurredAt;
        history.createdAt = now == null ? Instant.now() : now;
        return history;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getConversionId() {
        return conversionId;
    }

    public ConversionStatus getFromStatus() {
        return fromStatus;
    }

    public ConversionStatus getToStatus() {
        return toStatus;
    }

    public UUID getSourceWebhookEventId() {
        return sourceWebhookEventId;
    }

    public String getReason() {
        return reason;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
