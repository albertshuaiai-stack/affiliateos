package com.affiliateos.backend.usage.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Workspace usage record (4.12 design §3.3.9, Phase 1). Append-only: a
 * correction is a new record with a MANUAL source; rows are never updated or
 * deleted by the application. Idempotency is enforced by
 * {@code (workspace_id, metric, idempotency_key)}.
 */
@Entity
@Table(name = "usage_records")
public class UsageRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false, updatable = false, length = 80)
    private String metric;

    @Column(nullable = false, updatable = false, precision = 20, scale = 6)
    private BigDecimal quantity;

    @Column(nullable = false, updatable = false, length = 20)
    private String unit;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, updatable = false, length = 40)
    private UsageSourceType sourceType;

    @Column(name = "source_id", updatable = false, length = 128)
    private String sourceId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 200)
    private String idempotencyKey;

    @Column(name = "cost_amount", updatable = false, precision = 18, scale = 6)
    private BigDecimal costAmount;

    @Column(name = "cost_currency", updatable = false, length = 3)
    private String costCurrency;

    @Column(name = "model_pricing_id", updatable = false)
    private UUID modelPricingId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> details = new LinkedHashMap<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected UsageRecord() {
    }

    public UsageRecord(
            UUID workspaceId,
            String metric,
            BigDecimal quantity,
            String unit,
            Instant occurredAt,
            Instant recordedAt,
            UsageSourceType sourceType,
            String sourceId,
            String idempotencyKey,
            BigDecimal costAmount,
            String costCurrency,
            UUID modelPricingId,
            Map<String, Object> details
    ) {
        this.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        this.metric = Objects.requireNonNull(metric, "metric");
        this.quantity = Objects.requireNonNull(quantity, "quantity");
        this.unit = Objects.requireNonNull(unit, "unit");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.recordedAt = Objects.requireNonNull(recordedAt, "recordedAt");
        this.sourceType = Objects.requireNonNull(sourceType, "sourceType");
        this.sourceId = sourceId;
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        this.costAmount = costAmount;
        this.costCurrency = costCurrency;
        this.modelPricingId = modelPricingId;
        this.details = details == null ? new LinkedHashMap<>() : new LinkedHashMap<>(details);
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getMetric() {
        return metric;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public String getUnit() {
        return unit;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public UsageSourceType getSourceType() {
        return sourceType;
    }

    public String getSourceId() {
        return sourceId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public BigDecimal getCostAmount() {
        return costAmount;
    }

    public String getCostCurrency() {
        return costCurrency;
    }

    public UUID getModelPricingId() {
        return modelPricingId;
    }

    public Map<String, Object> getDetails() {
        return details == null ? Map.of() : Map.copyOf(details);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
