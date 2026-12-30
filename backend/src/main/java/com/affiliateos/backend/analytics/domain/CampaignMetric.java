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
 * Dimension-grain daily metrics (4.10 §3.3.2). Grain: workspace x metric_date
 * x currency x campaign x offer x channel x content (NULLS NOT DISTINCT on
 * the DB unique constraint). Labels are snapshots taken at refresh time.
 * Unmapped cost rows land in the NULL-dimension bucket with the
 * MISSING_MAPPING flag. Commission amounts are normalized into the cost
 * currency (FX_MISSING / MULTI_CURRENCY flags, same rules as DailyMetric).
 */
@Entity
@Table(name = "campaign_metrics")
public class CampaignMetric {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "metric_date", nullable = false, updatable = false)
    private LocalDate metricDate;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(name = "offer_id")
    private UUID offerId;

    @Column(length = 40)
    private String channel;

    @Column(name = "content_asset_id")
    private UUID contentAssetId;

    @Column(name = "campaign_name", length = 200)
    private String campaignName;

    @Column(name = "offer_name", length = 200)
    private String offerName;

    @Column(name = "channel_label", length = 120)
    private String channelLabel;

    @Column(name = "content_title", length = 300)
    private String contentTitle;

    @Column(nullable = false)
    private long impressions;

    @Column(nullable = false)
    private long clicks;

    @Column(name = "cost_amount", nullable = false, precision = 18, scale = 6)
    private BigDecimal costAmount;

    @Column(name = "conversions_pending", nullable = false)
    private int conversionsPending;

    @Column(name = "conversions_approved", nullable = false)
    private int conversionsApproved;

    @Column(name = "conversions_rejected", nullable = false)
    private int conversionsRejected;

    @Column(name = "conversions_reversed", nullable = false)
    private int conversionsReversed;

    @Column(name = "commission_pending", nullable = false, precision = 18, scale = 6)
    private BigDecimal commissionPending;

    @Column(name = "commission_approved", nullable = false, precision = 18, scale = 6)
    private BigDecimal commissionApproved;

    @Column(name = "commission_rejected", nullable = false, precision = 18, scale = 6)
    private BigDecimal commissionRejected;

    @Column(name = "commission_reversed", nullable = false, precision = 18, scale = 6)
    private BigDecimal commissionReversed;

    @Column(name = "fx_rate_avg", precision = 18, scale = 8)
    private BigDecimal fxRateAvg;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<String> flags = new ArrayList<>();

    @Column(name = "formula_version", nullable = false, length = 20)
    private String formulaVersion;

    @Column(name = "refreshed_by_run_id")
    private UUID refreshedByRunId;

    @Column(name = "refreshed_at", nullable = false)
    private Instant refreshedAt;

    protected CampaignMetric() {
    }

    public static CampaignMetric create(
            UUID workspaceId,
            LocalDate metricDate,
            String currency,
            UUID campaignId,
            UUID offerId,
            String channel,
            UUID contentAssetId,
            String campaignName,
            String offerName,
            String channelLabel,
            String contentTitle,
            long impressions,
            long clicks,
            BigDecimal costAmount,
            int conversionsPending,
            int conversionsApproved,
            int conversionsRejected,
            int conversionsReversed,
            BigDecimal commissionPending,
            BigDecimal commissionApproved,
            BigDecimal commissionRejected,
            BigDecimal commissionReversed,
            BigDecimal fxRateAvg,
            List<String> flags,
            String formulaVersion,
            UUID refreshedByRunId,
            Instant refreshedAt
    ) {
        CampaignMetric metric = new CampaignMetric();
        metric.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        metric.metricDate = Objects.requireNonNull(metricDate, "metricDate");
        metric.currency = Objects.requireNonNull(currency, "currency");
        metric.campaignId = campaignId;
        metric.offerId = offerId;
        metric.channel = channel;
        metric.contentAssetId = contentAssetId;
        metric.campaignName = campaignName;
        metric.offerName = offerName;
        metric.channelLabel = channelLabel;
        metric.contentTitle = contentTitle;
        metric.impressions = nonNegative(impressions, "impressions");
        metric.clicks = nonNegative(clicks, "clicks");
        metric.costAmount = nonNegative(costAmount, "costAmount");
        metric.conversionsPending = nonNegative(conversionsPending, "conversionsPending");
        metric.conversionsApproved = nonNegative(conversionsApproved, "conversionsApproved");
        metric.conversionsRejected = nonNegative(conversionsRejected, "conversionsRejected");
        metric.conversionsReversed = nonNegative(conversionsReversed, "conversionsReversed");
        metric.commissionPending = nonNegative(commissionPending, "commissionPending");
        metric.commissionApproved = nonNegative(commissionApproved, "commissionApproved");
        metric.commissionRejected = nonNegative(commissionRejected, "commissionRejected");
        metric.commissionReversed = nonNegative(commissionReversed, "commissionReversed");
        metric.fxRateAvg = fxRateAvg;
        metric.flags = flags == null ? new ArrayList<>() : new ArrayList<>(flags);
        metric.formulaVersion = Objects.requireNonNull(formulaVersion, "formulaVersion");
        metric.refreshedByRunId = refreshedByRunId;
        metric.refreshedAt = Objects.requireNonNull(refreshedAt, "refreshedAt");
        return metric;
    }

    private static long nonNegative(long value, String field) {
        if (value < 0) {
            throw new IllegalArgumentException(field + " must not be negative");
        }
        return value;
    }

    private static int nonNegative(int value, String field) {
        if (value < 0) {
            throw new IllegalArgumentException(field + " must not be negative");
        }
        return value;
    }

    private static BigDecimal nonNegative(BigDecimal value, String field) {
        Objects.requireNonNull(value, field);
        if (value.signum() < 0) {
            throw new IllegalArgumentException(field + " must not be negative");
        }
        return value;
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

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public String getChannel() {
        return channel;
    }

    public UUID getContentAssetId() {
        return contentAssetId;
    }

    public String getCampaignName() {
        return campaignName;
    }

    public String getOfferName() {
        return offerName;
    }

    public String getChannelLabel() {
        return channelLabel;
    }

    public String getContentTitle() {
        return contentTitle;
    }

    public long getImpressions() {
        return impressions;
    }

    public long getClicks() {
        return clicks;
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

    public BigDecimal getFxRateAvg() {
        return fxRateAvg;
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
