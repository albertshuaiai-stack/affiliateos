package com.affiliateos.backend.tracking.domain;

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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable reconciliation snapshot for one cell (customer, campaign, adgroup,
 * report_date) at an as_of instant. Historical snapshots are never updated;
 * recomputation writes new as_of rows. Includes fx_version, data_state,
 * freshness/completeness, attribution_model_version and metric_formula_version
 * (4.6 §15.6; formula v2 aligned with 4.10).
 */
@Entity
@Table(name = "reconciliation_records")
public class ReconciliationRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "run_id")
    private UUID runId;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "google_ads_customer_id", nullable = false, length = 64)
    private String googleAdsCustomerId;

    @Column(name = "traffic_source_account_id")
    private UUID trafficSourceAccountId;

    @Column(name = "google_ads_campaign_id", nullable = false, length = 64)
    private String googleAdsCampaignId;

    @Column(name = "google_ads_adgroup_id", nullable = false, length = 64)
    private String googleAdsAdgroupId = "";

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(name = "adgroup_id")
    private UUID adgroupId;

    @Column(name = "offer_id")
    private UUID offerId;

    @Column(name = "report_date", nullable = false, updatable = false)
    private LocalDate reportDate;

    @Column(name = "cost_currency", nullable = false, length = 3)
    private String costCurrency;

    @Column(name = "clicks")
    private Long clicks;

    @Column(name = "impressions")
    private Long impressions;

    @Column(name = "cost_amount")
    private BigDecimal costAmount;

    @Column(name = "conversions_pending", nullable = false)
    private int conversionsPending;

    @Column(name = "conversions_approved", nullable = false)
    private int conversionsApproved;

    @Column(name = "conversions_rejected", nullable = false)
    private int conversionsRejected;

    @Column(name = "conversions_reversed", nullable = false)
    private int conversionsReversed;

    @Column(name = "commission_pending", nullable = false)
    private BigDecimal commissionPending = BigDecimal.ZERO;

    @Column(name = "commission_approved", nullable = false)
    private BigDecimal commissionApproved = BigDecimal.ZERO;

    @Column(name = "commission_rejected", nullable = false)
    private BigDecimal commissionRejected = BigDecimal.ZERO;

    @Column(name = "commission_reversed", nullable = false)
    private BigDecimal commissionReversed = BigDecimal.ZERO;

    @Column(name = "commission_currency", length = 3)
    private String commissionCurrency;

    @Column(name = "commission_approved_normalized")
    private BigDecimal commissionApprovedNormalized;

    @Column(name = "fx_rate")
    private BigDecimal fxRate;

    @Column(name = "fx_source", length = 40)
    private String fxSource;

    @Column(name = "fx_effective_date")
    private LocalDate fxEffectiveDate;

    @Column(name = "fx_version")
    private Integer fxVersion;

    @Column(name = "roas")
    private BigDecimal roas;

    @Column(name = "epc")
    private BigDecimal epc;

    @Column(name = "cpa")
    private BigDecimal cpa;

    @Column(name = "conversion_rate")
    private BigDecimal conversionRate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReconciliationDataState status;

    @Enumerated(EnumType.STRING)
    @Column(name = "data_state", nullable = false, length = 20)
    private ReconciliationDataState dataState;

    @Column(name = "attribution_model_version", nullable = false, length = 20)
    private String attributionModelVersion = "v1";

    @Column(name = "metric_formula_version", nullable = false, length = 20)
    private String metricFormulaVersion = "v2";

    @Column(name = "freshness_at")
    private Instant freshnessAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "completeness", length = 20)
    private CompletenessState completeness;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "flags", nullable = false, columnDefinition = "jsonb")
    private List<String> flags = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "quality_flags", nullable = false, columnDefinition = "jsonb")
    private List<String> qualityFlags = new ArrayList<>();

    @Column(name = "as_of", nullable = false, updatable = false)
    private Instant asOf;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ReconciliationRecord() {
    }

    public static ReconciliationRecord create(
            UUID workspaceId,
            UUID runId,
            String googleAdsCustomerId,
            UUID trafficSourceAccountId,
            String googleAdsCampaignId,
            String googleAdsAdgroupId,
            UUID campaignId,
            UUID adgroupId,
            UUID offerId,
            LocalDate reportDate,
            String costCurrency,
            Long clicks,
            Long impressions,
            BigDecimal costAmount,
            int conversionsPending,
            int conversionsApproved,
            int conversionsRejected,
            int conversionsReversed,
            BigDecimal commissionPending,
            BigDecimal commissionApproved,
            BigDecimal commissionRejected,
            BigDecimal commissionReversed,
            String commissionCurrency,
            BigDecimal commissionApprovedNormalized,
            BigDecimal fxRate,
            String fxSource,
            LocalDate fxEffectiveDate,
            Integer fxVersion,
            BigDecimal roas,
            BigDecimal epc,
            BigDecimal cpa,
            BigDecimal conversionRate,
            ReconciliationDataState status,
            ReconciliationDataState dataState,
            String attributionModelVersion,
            String metricFormulaVersion,
            Instant freshnessAt,
            CompletenessState completeness,
            List<String> flags,
            List<String> qualityFlags,
            Instant asOf,
            Instant now
    ) {
        ReconciliationRecord record = new ReconciliationRecord();
        record.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        record.runId = runId;
        record.googleAdsCustomerId = Objects.requireNonNull(googleAdsCustomerId, "googleAdsCustomerId cannot be null");
        record.trafficSourceAccountId = trafficSourceAccountId;
        record.googleAdsCampaignId = Objects.requireNonNull(googleAdsCampaignId, "googleAdsCampaignId cannot be null");
        record.googleAdsAdgroupId = googleAdsAdgroupId == null || googleAdsAdgroupId.isBlank()
                ? "" : googleAdsAdgroupId.trim();
        record.campaignId = campaignId;
        record.adgroupId = adgroupId;
        record.offerId = offerId;
        record.reportDate = Objects.requireNonNull(reportDate, "reportDate cannot be null");
        record.costCurrency = Objects.requireNonNull(costCurrency, "costCurrency cannot be null");
        record.clicks = clicks;
        record.impressions = impressions;
        record.costAmount = costAmount;
        record.conversionsPending = conversionsPending;
        record.conversionsApproved = conversionsApproved;
        record.conversionsRejected = conversionsRejected;
        record.conversionsReversed = conversionsReversed;
        record.commissionPending = commissionPending == null ? BigDecimal.ZERO : commissionPending;
        record.commissionApproved = commissionApproved == null ? BigDecimal.ZERO : commissionApproved;
        record.commissionRejected = commissionRejected == null ? BigDecimal.ZERO : commissionRejected;
        record.commissionReversed = commissionReversed == null ? BigDecimal.ZERO : commissionReversed;
        record.commissionCurrency = commissionCurrency;
        record.commissionApprovedNormalized = commissionApprovedNormalized;
        record.fxRate = fxRate;
        record.fxSource = fxSource;
        record.fxEffectiveDate = fxEffectiveDate;
        record.fxVersion = fxVersion;
        record.roas = roas;
        record.epc = epc;
        record.cpa = cpa;
        record.conversionRate = conversionRate;
        record.status = Objects.requireNonNull(status, "status cannot be null");
        record.dataState = dataState == null ? status : dataState;
        record.attributionModelVersion = attributionModelVersion == null || attributionModelVersion.isBlank()
                ? "v1" : attributionModelVersion.trim();
        record.metricFormulaVersion = metricFormulaVersion == null || metricFormulaVersion.isBlank()
                ? "v2" : metricFormulaVersion.trim();
        record.freshnessAt = freshnessAt;
        record.completeness = completeness;
        record.flags = flags == null ? new ArrayList<>() : new ArrayList<>(flags);
        record.qualityFlags = qualityFlags == null ? new ArrayList<>() : new ArrayList<>(qualityFlags);
        record.asOf = Objects.requireNonNull(asOf, "asOf cannot be null");
        record.createdAt = now == null ? Instant.now() : now;
        return record;
    }

    public UUID getId() {
        return id;
    }

    public UUID getRunId() {
        return runId;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getGoogleAdsCustomerId() {
        return googleAdsCustomerId;
    }

    public UUID getTrafficSourceAccountId() {
        return trafficSourceAccountId;
    }

    public String getGoogleAdsCampaignId() {
        return googleAdsCampaignId;
    }

    public String getGoogleAdsAdgroupId() {
        return googleAdsAdgroupId;
    }

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getAdgroupId() {
        return adgroupId;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public LocalDate getReportDate() {
        return reportDate;
    }

    public String getCostCurrency() {
        return costCurrency;
    }

    public Long getClicks() {
        return clicks;
    }

    public Long getImpressions() {
        return impressions;
    }

    public BigDecimal getCostAmount() {
        return costAmount;
    }

    public int getConversionsPending() {
        return conversionsPending;
    }

    public int getConversionsApproved() {
        return conversionsApproved;
    }

    public int getConversionsRejected() {
        return conversionsRejected;
    }

    public int getConversionsReversed() {
        return conversionsReversed;
    }

    public BigDecimal getCommissionPending() {
        return commissionPending;
    }

    public BigDecimal getCommissionApproved() {
        return commissionApproved;
    }

    public BigDecimal getCommissionRejected() {
        return commissionRejected;
    }

    public BigDecimal getCommissionReversed() {
        return commissionReversed;
    }

    public String getCommissionCurrency() {
        return commissionCurrency;
    }

    public BigDecimal getCommissionApprovedNormalized() {
        return commissionApprovedNormalized;
    }

    public BigDecimal getFxRate() {
        return fxRate;
    }

    public String getFxSource() {
        return fxSource;
    }

    public LocalDate getFxEffectiveDate() {
        return fxEffectiveDate;
    }

    public Integer getFxVersion() {
        return fxVersion;
    }

    public BigDecimal getRoas() {
        return roas;
    }

    public BigDecimal getEpc() {
        return epc;
    }

    public BigDecimal getCpa() {
        return cpa;
    }

    public BigDecimal getConversionRate() {
        return conversionRate;
    }

    public ReconciliationDataState getStatus() {
        return status;
    }

    public ReconciliationDataState getDataState() {
        return dataState;
    }

    public String getAttributionModelVersion() {
        return attributionModelVersion;
    }

    public String getMetricFormulaVersion() {
        return metricFormulaVersion;
    }

    public Instant getFreshnessAt() {
        return freshnessAt;
    }

    public CompletenessState getCompleteness() {
        return completeness;
    }

    public List<String> getFlags() {
        return new ArrayList<>(flags);
    }

    public List<String> getQualityFlags() {
        return new ArrayList<>(qualityFlags);
    }

    public Instant getAsOf() {
        return asOf;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
