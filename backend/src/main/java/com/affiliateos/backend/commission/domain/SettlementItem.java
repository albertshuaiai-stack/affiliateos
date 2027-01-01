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
@Table(name = "settlement_items")
public class SettlementItem {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "settlement_id")
    private UUID settlementId;

    @Column(name = "entry_id")
    private UUID entryId;

    @Column(name = "amount_snapshot")
    private BigDecimal amountSnapshot;

    @Column(name = "currency")
    private String currency;

    @Column(name = "metric_date")
    private LocalDate metricDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32)
    private SettlementItemStatus status;

    @Column(name = "effective_at")
    private Instant effectiveAt;

    @Column(name = "recorded_at")
    private Instant recordedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "voided_at")
    private Instant voidedAt;

    public SettlementItem() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getSettlementId() {
        return settlementId;
    }

    public UUID getEntryId() {
        return entryId;
    }

    public BigDecimal getAmountSnapshot() {
        return amountSnapshot;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getMetricDate() {
        return metricDate;
    }

    public SettlementItemStatus getStatus() {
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

    public Instant getVoidedAt() {
        return voidedAt;
    }
    public void setId(UUID id) {
        this.id = id;
    }

    public void setWorkspaceId(UUID workspaceId) {
        this.workspaceId = workspaceId;
    }

    public void setSettlementId(UUID settlementId) {
        this.settlementId = settlementId;
    }

    public void setEntryId(UUID entryId) {
        this.entryId = entryId;
    }

    public void setAmountSnapshot(BigDecimal amountSnapshot) {
        this.amountSnapshot = amountSnapshot;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public void setMetricDate(LocalDate metricDate) {
        this.metricDate = metricDate;
    }

    public void setStatus(SettlementItemStatus status) {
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

    public void setVoidedAt(Instant voidedAt) {
        this.voidedAt = voidedAt;
    }
}
