package com.affiliateos.backend.analytics.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Commission revenue aggregate (4.10 §3.3.3). Grain: workspace x metric_date
 * x currency (original commission currency, no FX conversion) x status x
 * offer_id x network_account_id. Amounts are 6-digit HALF_UP.
 */
@Entity
@Table(name = "revenue_metrics")
public class RevenueMetric {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "metric_date", nullable = false, updatable = false)
    private LocalDate metricDate;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(nullable = false, length = 20, updatable = false)
    private String status;

    @Column(name = "offer_id", updatable = false)
    private UUID offerId;

    @Column(name = "network_account_id", updatable = false)
    private UUID networkAccountId;

    @Column(name = "commission_amount", nullable = false, precision = 18, scale = 6)
    private BigDecimal commissionAmount;

    @Column(name = "commission_count", nullable = false)
    private int commissionCount;

    @Column(name = "offer_name", length = 200)
    private String offerName;

    @Column(name = "network_label", length = 160)
    private String networkLabel;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<String> flags = new ArrayList<>();

    @Column(name = "formula_version", nullable = false, length = 20)
    private String formulaVersion;

    @Column(name = "refreshed_by_run_id")
    private UUID refreshedByRunId;

    @Column(name = "refreshed_at", nullable = false)
    private Instant refreshedAt;

    protected RevenueMetric() {
    }

    public static RevenueMetric create(
            UUID workspaceId,
            LocalDate metricDate,
            String currency,
            String status,
            UUID offerId,
            UUID networkAccountId,
            BigDecimal commissionAmount,
            int commissionCount,
            String offerName,
            String networkLabel,
            List<String> flags,
            String formulaVersion,
            UUID refreshedByRunId,
            Instant refreshedAt
    ) {
        RevenueMetric metric = new RevenueMetric();
        metric.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        metric.metricDate = Objects.requireNonNull(metricDate, "metricDate");
        metric.currency = Objects.requireNonNull(currency, "currency");
        metric.status = Objects.requireNonNull(status, "status");
        metric.offerId = offerId;
        metric.networkAccountId = networkAccountId;
        metric.commissionAmount = Objects.requireNonNull(commissionAmount, "commissionAmount");
        metric.commissionCount = commissionCount;
        metric.offerName = offerName;
        metric.networkLabel = networkLabel;
        metric.flags = flags == null ? new ArrayList<>() : new ArrayList<>(flags);
        metric.formulaVersion = Objects.requireNonNull(formulaVersion, "formulaVersion");
        metric.refreshedByRunId = refreshedByRunId;
        metric.refreshedAt = Objects.requireNonNull(refreshedAt, "refreshedAt");
        return metric;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public LocalDate getMetricDate() {
        return metricDate;
    }

    public String getCurrency() {
        return currency;
    }

    public String getStatus() {
        return status;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public UUID getNetworkAccountId() {
        return networkAccountId;
    }

    public BigDecimal getCommissionAmount() {
        return commissionAmount;
    }

    public int getCommissionCount() {
        return commissionCount;
    }

    public String getOfferName() {
        return offerName;
    }

    public String getNetworkLabel() {
        return networkLabel;
    }

    public List<String> getFlags() {
        return flags == null ? List.of() : List.copyOf(flags);
    }

    public String getFormulaVersion() {
        return formulaVersion;
    }

    public UUID getRefreshedByRunId() {
        return refreshedByRunId;
    }

    public Instant getRefreshedAt() {
        return refreshedAt;
    }
}
