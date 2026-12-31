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
@Table(name = "commission_current_state")
public class CommissionCurrentState {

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
    @Column(name = "status", length = 32)
    private CommissionCurrentStatus status;

    @Column(name = "amount")
    private BigDecimal amount;

    @Column(name = "currency")
    private String currency;

    @Column(name = "metric_date")
    private LocalDate metricDate;

    @Column(name = "occurred_at")
    private Instant occurredAt;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "reversed_at")
    private Instant reversedAt;

    @Column(name = "latest_entry_id")
    private UUID latestEntryId;

    @Column(name = "latest_platform_entry_id")
    private UUID latestPlatformEntryId;

    @Column(name = "adjustment_approved_amount")
    private BigDecimal adjustmentApprovedAmount;

    @Column(name = "reversed_amount")
    private BigDecimal reversedAmount;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "flags", columnDefinition = "jsonb")
    private List<String> flags;

    @Column(name = "rebuild_version")
    private int rebuildVersion;

    @Column(name = "updated_at")
    private Instant updatedAt;

    public CommissionCurrentState() {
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

    public CommissionCurrentStatus getStatus() {
        return status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getMetricDate() {
        return metricDate;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public Instant getReversedAt() {
        return reversedAt;
    }

    public UUID getLatestEntryId() {
        return latestEntryId;
    }

    public UUID getLatestPlatformEntryId() {
        return latestPlatformEntryId;
    }

    public BigDecimal getAdjustmentApprovedAmount() {
        return adjustmentApprovedAmount;
    }

    public BigDecimal getReversedAmount() {
        return reversedAmount;
    }

    public List<String> getFlags() {
        return flags;
    }

    public int getRebuildVersion() {
        return rebuildVersion;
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

    public void setCampaignId(UUID campaignId) {
        this.campaignId = campaignId;
    }

    public void setNetworkAccountId(UUID networkAccountId) {
        this.networkAccountId = networkAccountId;
    }

    public void setStatus(CommissionCurrentStatus status) {
        this.status = status;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public void setMetricDate(LocalDate metricDate) {
        this.metricDate = metricDate;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    public void setApprovedAt(Instant approvedAt) {
        this.approvedAt = approvedAt;
    }

    public void setReversedAt(Instant reversedAt) {
        this.reversedAt = reversedAt;
    }

    public void setLatestEntryId(UUID latestEntryId) {
        this.latestEntryId = latestEntryId;
    }

    public void setLatestPlatformEntryId(UUID latestPlatformEntryId) {
        this.latestPlatformEntryId = latestPlatformEntryId;
    }

    public void setAdjustmentApprovedAmount(BigDecimal adjustmentApprovedAmount) {
        this.adjustmentApprovedAmount = adjustmentApprovedAmount;
    }

    public void setReversedAmount(BigDecimal reversedAmount) {
        this.reversedAmount = reversedAmount;
    }

    public void setFlags(List<String> flags) {
        this.flags = flags;
    }

    public void setRebuildVersion(int rebuildVersion) {
        this.rebuildVersion = rebuildVersion;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
