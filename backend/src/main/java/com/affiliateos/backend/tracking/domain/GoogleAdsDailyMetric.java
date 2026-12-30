package com.affiliateos.backend.tracking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Google Ads campaign / adgroup / day fact row. Unique cell: (workspace,
 * customer, campaign, adgroup, report_date); '' adgroup id is the campaign-row
 * sentinel. Last-write-wins across batches (corrections accepted).
 */
@Entity
@Table(name = "google_ads_daily_metrics")
public class GoogleAdsDailyMetric {

    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");
    private static final Pattern CUSTOMER = Pattern.compile("^[0-9]{4,33}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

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

    @Column(name = "report_date", nullable = false)
    private LocalDate reportDate;

    @Column(name = "impressions", nullable = false)
    private long impressions;

    @Column(name = "clicks", nullable = false)
    private long clicks;

    @Column(name = "cost", nullable = false)
    private BigDecimal cost = BigDecimal.ZERO;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private MetricSource source = MetricSource.ADS_FRONT_PUSH;

    @Column(name = "batch_id")
    private UUID batchId;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected GoogleAdsDailyMetric() {
    }

    public static GoogleAdsDailyMetric create(
            UUID workspaceId,
            UUID trafficSourceAccountId,
            String googleAdsCustomerId,
            String googleAdsCampaignId,
            String googleAdsAdgroupId,
            LocalDate reportDate,
            long impressions,
            long clicks,
            BigDecimal cost,
            String currency,
            MetricSource source,
            UUID batchId,
            Instant now
    ) {
        GoogleAdsDailyMetric metric = new GoogleAdsDailyMetric();
        metric.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        metric.trafficSourceAccountId = trafficSourceAccountId;
        metric.googleAdsCustomerId = normalizeCustomer(googleAdsCustomerId);
        metric.googleAdsCampaignId = normalizeRequired(googleAdsCampaignId, "googleAdsCampaignId", 64);
        metric.googleAdsAdgroupId = googleAdsAdgroupId == null || googleAdsAdgroupId.isBlank()
                ? "" : normalizeRequired(googleAdsAdgroupId, "googleAdsAdgroupId", 64);
        metric.reportDate = Objects.requireNonNull(reportDate, "reportDate cannot be null");
        metric.impressions = normalizeCount(impressions, "impressions");
        metric.clicks = normalizeCount(clicks, "clicks");
        metric.cost = normalizeCost(cost);
        metric.currency = normalizeCurrency(currency);
        metric.source = source == null ? MetricSource.ADS_FRONT_PUSH : source;
        metric.batchId = batchId;
        Instant at = now == null ? Instant.now() : now;
        metric.receivedAt = at;
        metric.createdAt = at;
        metric.updatedAt = at;
        return metric;
    }

    /**
     * Last-write-wins upsert for a later batch (correction). Identity columns
     * (workspace/customer/campaign/adgroup/date) never change.
     */
    public void applyValues(
            long impressions,
            long clicks,
            BigDecimal cost,
            String currency,
            MetricSource source,
            UUID batchId,
            Instant receivedAt
    ) {
        this.impressions = normalizeCount(impressions, "impressions");
        this.clicks = normalizeCount(clicks, "clicks");
        this.cost = normalizeCost(cost);
        this.currency = normalizeCurrency(currency);
        this.source = source == null ? this.source : source;
        this.batchId = batchId;
        this.receivedAt = receivedAt == null ? Instant.now() : receivedAt;
    }

    private static String normalizeCustomer(String value) {
        if (value == null || !CUSTOMER.matcher(value.trim()).matches()) {
            throw new IllegalArgumentException("googleAdsCustomerId must be a numeric customer id");
        }
        return value.trim();
    }

    private static String normalizeRequired(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(field + " exceeds " + maxLength + " characters");
        }
        return trimmed;
    }

    private static long normalizeCount(long value, String field) {
        if (value < 0) {
            throw new IllegalArgumentException(field + " must not be negative");
        }
        return value;
    }

    private static BigDecimal normalizeCost(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value.signum() < 0 || value.scale() > 6) {
            throw new IllegalArgumentException("cost must be non-negative with at most 6 decimals");
        }
        return value;
    }

    private static String normalizeCurrency(String value) {
        if (value == null || !CURRENCY.matcher(value.trim().toUpperCase(Locale.ROOT)).matches()) {
            throw new IllegalArgumentException("currency must be an ISO-4217 code");
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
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

    public LocalDate getReportDate() {
        return reportDate;
    }

    public long getImpressions() {
        return impressions;
    }

    public long getClicks() {
        return clicks;
    }

    public BigDecimal getCost() {
        return cost;
    }

    public String getCurrency() {
        return currency;
    }

    public MetricSource getSource() {
        return source;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
