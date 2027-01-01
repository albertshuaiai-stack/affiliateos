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
@Table(name = "commission_platform_observations")
public class CommissionPlatformObservation {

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
    @Column(name = "observed_status", length = 32)
    private ObservationStatus observedStatus;

    @Column(name = "raw_amount")
    private BigDecimal rawAmount;

    @Column(name = "raw_currency")
    private String rawCurrency;

    @Column(name = "raw_commission_amount")
    private BigDecimal rawCommissionAmount;

    @Column(name = "raw_commission_currency")
    private String rawCommissionCurrency;

    @Column(name = "conversion_time")
    private Instant conversionTime;

    @Column(name = "campaign_local_date")
    private LocalDate campaignLocalDate;

    @Column(name = "metric_date")
    private LocalDate metricDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_kind", length = 32)
    private ObservationSourceKind sourceKind;

    @Column(name = "source_event_id")
    private String sourceEventId;

    @Column(name = "source_webhook_event_id")
    private UUID sourceWebhookEventId;

    @Column(name = "observation_fingerprint")
    private String observationFingerprint;

    @Column(name = "effective_at")
    private Instant effectiveAt;

    @Column(name = "recorded_at")
    private Instant recordedAt;

    @Column(name = "observed_at")
    private Instant observedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    public CommissionPlatformObservation() {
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

    public ObservationStatus getObservedStatus() {
        return observedStatus;
    }

    public BigDecimal getRawAmount() {
        return rawAmount;
    }

    public String getRawCurrency() {
        return rawCurrency;
    }

    public BigDecimal getRawCommissionAmount() {
        return rawCommissionAmount;
    }

    public String getRawCommissionCurrency() {
        return rawCommissionCurrency;
    }

    public Instant getConversionTime() {
        return conversionTime;
    }

    public LocalDate getCampaignLocalDate() {
        return campaignLocalDate;
    }

    public LocalDate getMetricDate() {
        return metricDate;
    }

    public ObservationSourceKind getSourceKind() {
        return sourceKind;
    }

    public String getSourceEventId() {
        return sourceEventId;
    }

    public UUID getSourceWebhookEventId() {
        return sourceWebhookEventId;
    }

    public String getObservationFingerprint() {
        return observationFingerprint;
    }

    public Instant getEffectiveAt() {
        return effectiveAt;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public Instant getObservedAt() {
        return observedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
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

    public void setObservedStatus(ObservationStatus observedStatus) {
        this.observedStatus = observedStatus;
    }

    public void setRawAmount(BigDecimal rawAmount) {
        this.rawAmount = rawAmount;
    }

    public void setRawCurrency(String rawCurrency) {
        this.rawCurrency = rawCurrency;
    }

    public void setRawCommissionAmount(BigDecimal rawCommissionAmount) {
        this.rawCommissionAmount = rawCommissionAmount;
    }

    public void setRawCommissionCurrency(String rawCommissionCurrency) {
        this.rawCommissionCurrency = rawCommissionCurrency;
    }

    public void setConversionTime(Instant conversionTime) {
        this.conversionTime = conversionTime;
    }

    public void setCampaignLocalDate(LocalDate campaignLocalDate) {
        this.campaignLocalDate = campaignLocalDate;
    }

    public void setMetricDate(LocalDate metricDate) {
        this.metricDate = metricDate;
    }

    public void setSourceKind(ObservationSourceKind sourceKind) {
        this.sourceKind = sourceKind;
    }

    public void setSourceEventId(String sourceEventId) {
        this.sourceEventId = sourceEventId;
    }

    public void setSourceWebhookEventId(UUID sourceWebhookEventId) {
        this.sourceWebhookEventId = sourceWebhookEventId;
    }

    public void setObservationFingerprint(String observationFingerprint) {
        this.observationFingerprint = observationFingerprint;
    }

    public void setEffectiveAt(Instant effectiveAt) {
        this.effectiveAt = effectiveAt;
    }

    public void setRecordedAt(Instant recordedAt) {
        this.recordedAt = recordedAt;
    }

    public void setObservedAt(Instant observedAt) {
        this.observedAt = observedAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
