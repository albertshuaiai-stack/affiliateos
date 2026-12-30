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
@Table(name = "commission_transactions")
public class CommissionTransaction {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "conversion_id")
    private UUID conversionId;

    @Column(name = "offer_id")
    private UUID offerId;

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(name = "network_account_id")
    private UUID networkAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", length = 32)
    private CommissionEntryType entryType;

    @Column(name = "entry_seq")
    private int entrySeq;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32)
    private CommissionEntryStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin", length = 32)
    private CommissionOrigin origin;

    @Column(name = "amount")
    private BigDecimal amount;

    @Column(name = "currency")
    private String currency;

    @Column(name = "base_amount")
    private BigDecimal baseAmount;

    @Column(name = "base_currency")
    private String baseCurrency;

    @Column(name = "metric_date")
    private LocalDate metricDate;

    @Column(name = "occurred_at")
    private Instant occurredAt;

    @Column(name = "platform_observation_id")
    private UUID platformObservationId;

    @Column(name = "target_entry_id")
    private UUID targetEntryId;

    @Column(name = "adjustment_id")
    private UUID adjustmentId;

    @Column(name = "rule_id")
    private UUID ruleId;

    @Column(name = "rule_type")
    private String ruleType;

    @Column(name = "rule_version")
    private String ruleVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "rule_snapshot", columnDefinition = "jsonb")
    private Map<String, Object> ruleSnapshot;

    @Column(name = "rule_snapshot_hash")
    private String ruleSnapshotHash;

    @Column(name = "engine_version")
    private String engineVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "calculation_snapshot", columnDefinition = "jsonb")
    private Map<String, Object> calculationSnapshot;

    @Column(name = "reason_code")
    private String reasonCode;

    @Column(name = "reason")
    private String reason;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "effective_at")
    private Instant effectiveAt;

    @Column(name = "recorded_at")
    private Instant recordedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    protected CommissionTransaction() {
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

    public UUID getOfferId() {
        return offerId;
    }

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getNetworkAccountId() {
        return networkAccountId;
    }

    public CommissionEntryType getEntryType() {
        return entryType;
    }

    public int getEntrySeq() {
        return entrySeq;
    }

    public CommissionEntryStatus getStatus() {
        return status;
    }

    public CommissionOrigin getOrigin() {
        return origin;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBaseAmount() {
        return baseAmount;
    }

    public String getBaseCurrency() {
        return baseCurrency;
    }

    public LocalDate getMetricDate() {
        return metricDate;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public UUID getPlatformObservationId() {
        return platformObservationId;
    }

    public UUID getTargetEntryId() {
        return targetEntryId;
    }

    public UUID getAdjustmentId() {
        return adjustmentId;
    }

    public UUID getRuleId() {
        return ruleId;
    }

    public String getRuleType() {
        return ruleType;
    }

    public String getRuleVersion() {
        return ruleVersion;
    }

    public Map<String, Object> getRuleSnapshot() {
        return ruleSnapshot;
    }

    public String getRuleSnapshotHash() {
        return ruleSnapshotHash;
    }

    public String getEngineVersion() {
        return engineVersion;
    }

    public Map<String, Object> getCalculationSnapshot() {
        return calculationSnapshot;
    }

    public String getReasonCode() {
        return reasonCode;
    }

    public String getReason() {
        return reason;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getEffectiveAt() {
        return effectiveAt;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
