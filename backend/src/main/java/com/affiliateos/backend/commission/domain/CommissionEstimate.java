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
@Table(name = "commission_estimates")
public class CommissionEstimate {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "conversion_id")
    private UUID conversionId;

    @Column(name = "offer_id")
    private UUID offerId;

    @Column(name = "network_account_id")
    private UUID networkAccountId;

    @Column(name = "metric_date")
    private LocalDate metricDate;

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

    @Column(name = "base_amount")
    private BigDecimal baseAmount;

    @Column(name = "base_currency")
    private String baseCurrency;

    @Column(name = "rate_applied")
    private BigDecimal rateApplied;

    @Column(name = "estimated_amount")
    private BigDecimal estimatedAmount;

    @Column(name = "currency")
    private String currency;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "calculation_snapshot", columnDefinition = "jsonb")
    private Map<String, Object> calculationSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32)
    private CommissionEstimateStatus status;

    @Column(name = "effective_at")
    private Instant effectiveAt;

    @Column(name = "recorded_at")
    private Instant recordedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    public CommissionEstimate() {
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

    public UUID getNetworkAccountId() {
        return networkAccountId;
    }

    public LocalDate getMetricDate() {
        return metricDate;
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

    public BigDecimal getBaseAmount() {
        return baseAmount;
    }

    public String getBaseCurrency() {
        return baseCurrency;
    }

    public BigDecimal getRateApplied() {
        return rateApplied;
    }

    public BigDecimal getEstimatedAmount() {
        return estimatedAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public Map<String, Object> getCalculationSnapshot() {
        return calculationSnapshot;
    }

    public CommissionEstimateStatus getStatus() {
        return status;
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

    public Instant getUpdatedAt() {
        return updatedAt;
    }
    public void setId(UUID id) {
        this.id = id;
    }

    public void setWorkspaceId(UUID workspaceId) {
        this.workspaceId = workspaceId;
    }

    public void setConversionId(UUID conversionId) {
        this.conversionId = conversionId;
    }

    public void setOfferId(UUID offerId) {
        this.offerId = offerId;
    }

    public void setNetworkAccountId(UUID networkAccountId) {
        this.networkAccountId = networkAccountId;
    }

    public void setMetricDate(LocalDate metricDate) {
        this.metricDate = metricDate;
    }

    public void setRuleId(UUID ruleId) {
        this.ruleId = ruleId;
    }

    public void setRuleType(String ruleType) {
        this.ruleType = ruleType;
    }

    public void setRuleVersion(String ruleVersion) {
        this.ruleVersion = ruleVersion;
    }

    public void setRuleSnapshot(Map<String, Object> ruleSnapshot) {
        this.ruleSnapshot = ruleSnapshot;
    }

    public void setRuleSnapshotHash(String ruleSnapshotHash) {
        this.ruleSnapshotHash = ruleSnapshotHash;
    }

    public void setEngineVersion(String engineVersion) {
        this.engineVersion = engineVersion;
    }

    public void setBaseAmount(BigDecimal baseAmount) {
        this.baseAmount = baseAmount;
    }

    public void setBaseCurrency(String baseCurrency) {
        this.baseCurrency = baseCurrency;
    }

    public void setRateApplied(BigDecimal rateApplied) {
        this.rateApplied = rateApplied;
    }

    public void setEstimatedAmount(BigDecimal estimatedAmount) {
        this.estimatedAmount = estimatedAmount;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public void setCalculationSnapshot(Map<String, Object> calculationSnapshot) {
        this.calculationSnapshot = calculationSnapshot;
    }

    public void setStatus(CommissionEstimateStatus status) {
        this.status = status;
    }

    public void setEffectiveAt(Instant effectiveAt) {
        this.effectiveAt = effectiveAt;
    }

    public void setRecordedAt(Instant recordedAt) {
        this.recordedAt = recordedAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
