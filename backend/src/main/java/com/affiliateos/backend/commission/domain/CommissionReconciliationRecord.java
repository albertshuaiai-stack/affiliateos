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
@Table(name = "commission_reconciliation_records")
public class CommissionReconciliationRecord {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "network_account_id")
    private UUID networkAccountId;

    @Column(name = "settlement_id")
    private UUID settlementId;

    @Column(name = "currency")
    private String currency;

    @Column(name = "period_start")
    private LocalDate periodStart;

    @Column(name = "period_end")
    private LocalDate periodEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "comparison_scope", length = 32)
    private CommissionReconScope comparisonScope;

    @Enumerated(EnumType.STRING)
    @Column(name = "check_type", length = 32)
    private CommissionReconCheckType checkType;

    @Column(name = "expected_amount")
    private BigDecimal expectedAmount;

    @Column(name = "expected_transaction_count")
    private int expectedTransactionCount;

    @Column(name = "actual_amount")
    private BigDecimal actualAmount;

    @Column(name = "actual_transaction_count")
    private Integer actualTransactionCount;

    @Column(name = "difference_amount")
    private BigDecimal differenceAmount;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "difference_details", columnDefinition = "jsonb")
    private Map<String, Object> differenceDetails;

    @Column(name = "external_settlement_id")
    private String externalSettlementId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32)
    private CommissionReconRecordStatus status;

    @Column(name = "resolution_note")
    private String resolutionNote;

    @Column(name = "resolved_by")
    private UUID resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "run_id")
    private UUID runId;

    @Column(name = "as_of")
    private Instant asOf;

    @Column(name = "effective_at")
    private Instant effectiveAt;

    @Column(name = "recorded_at")
    private Instant recordedAt;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected CommissionReconciliationRecord() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getNetworkAccountId() {
        return networkAccountId;
    }

    public UUID getSettlementId() {
        return settlementId;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getPeriodStart() {
        return periodStart;
    }

    public LocalDate getPeriodEnd() {
        return periodEnd;
    }

    public CommissionReconScope getComparisonScope() {
        return comparisonScope;
    }

    public CommissionReconCheckType getCheckType() {
        return checkType;
    }

    public BigDecimal getExpectedAmount() {
        return expectedAmount;
    }

    public int getExpectedTransactionCount() {
        return expectedTransactionCount;
    }

    public BigDecimal getActualAmount() {
        return actualAmount;
    }

    public Integer getActualTransactionCount() {
        return actualTransactionCount;
    }

    public BigDecimal getDifferenceAmount() {
        return differenceAmount;
    }

    public Map<String, Object> getDifferenceDetails() {
        return differenceDetails;
    }

    public String getExternalSettlementId() {
        return externalSettlementId;
    }

    public CommissionReconRecordStatus getStatus() {
        return status;
    }

    public String getResolutionNote() {
        return resolutionNote;
    }

    public UUID getResolvedBy() {
        return resolvedBy;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public UUID getRunId() {
        return runId;
    }

    public Instant getAsOf() {
        return asOf;
    }

    public Instant getEffectiveAt() {
        return effectiveAt;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
