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
 * Normalized platform conversion. Idempotency key: (network_account_id,
 * external_conversion_id). Also carries the latest attribution redundancy for
 * 4.7/4.10 readers; raw conversion fields never change on rematch.
 */
@Entity
@Table(name = "conversions")
public class Conversion {

    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000000");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "network_account_id", nullable = false, updatable = false)
    private UUID networkAccountId;

    @Column(name = "external_conversion_id", nullable = false, length = 255)
    private String externalConversionId;

    @Column(name = "external_order_id", length = 255)
    private String externalOrderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ConversionStatus status = ConversionStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_status", nullable = false, length = 20)
    private MatchStatus matchStatus = MatchStatus.UNMATCHED;

    @Column(name = "amount")
    private BigDecimal amount;

    @Column(name = "amount_currency", length = 3)
    private String amountCurrency;

    @Column(name = "commission_amount")
    private BigDecimal commissionAmount;

    @Column(name = "commission_currency", length = 3)
    private String commissionCurrency;

    @Column(name = "conversion_time")
    private Instant conversionTime;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "last_event_at", nullable = false)
    private Instant lastEventAt;

    @Column(name = "subid_raw", length = 1024)
    private String subidRaw;

    @Column(name = "subid2_raw", length = 1024)
    private String subid2Raw;

    @Column(name = "traffic_source", nullable = false, length = 40)
    private String trafficSource = "GOOGLE_ADS";

    @Column(name = "external_account_id", length = 64)
    private String externalAccountId;

    @Column(name = "external_campaign_id", length = 64)
    private String externalCampaignId;

    @Column(name = "external_adgroup_id", length = 64)
    private String externalAdgroupId;

    @Column(name = "external_ad_id", length = 64)
    private String externalAdId;

    @Column(name = "external_click_id", length = 255)
    private String externalClickId;

    @Enumerated(EnumType.STRING)
    @Column(name = "attribution_method", nullable = false, length = 40)
    private AttributionMethod attributionMethod = AttributionMethod.PLATFORM_LAST_CLICK_SUBID;

    @Column(name = "attribution_window", nullable = false, length = 20)
    private String attributionWindow = "platform";

    @Column(name = "attribution_version", nullable = false)
    private int attributionVersion = 1;

    @Column(name = "attribution_model_version", nullable = false, length = 20)
    private String attributionModelVersion = "v1";

    @Column(name = "google_ads_customer_id", length = 64)
    private String googleAdsCustomerId;

    @Column(name = "google_ads_campaign_id", length = 64)
    private String googleAdsCampaignId;

    @Column(name = "google_ads_adgroup_id", length = 64)
    private String googleAdsAdgroupId;

    @Column(name = "gclid", length = 128)
    private String gclid;

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(name = "adgroup_id")
    private UUID adgroupId;

    @Column(name = "offer_id")
    private UUID offerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "attribution_level", nullable = false, length = 20)
    private AttributionLevel attributionLevel = AttributionLevel.NONE;

    @Column(name = "campaign_local_date")
    private LocalDate campaignLocalDate;

    @Column(name = "is_test", nullable = false)
    private boolean test;

    @Column(name = "first_webhook_event_id")
    private UUID firstWebhookEventId;

    @Column(name = "last_webhook_event_id")
    private UUID lastWebhookEventId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Conversion() {
    }

    public static Conversion create(
            UUID workspaceId,
            UUID networkAccountId,
            String externalConversionId,
            String externalOrderId,
            ConversionStatus status,
            BigDecimal amount,
            String amountCurrency,
            BigDecimal commissionAmount,
            String commissionCurrency,
            Instant conversionTime,
            String subidRaw,
            String subid2Raw,
            boolean isTest,
            UUID firstWebhookEventId,
            Instant now
    ) {
        Conversion conversion = new Conversion();
        conversion.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        conversion.networkAccountId = Objects.requireNonNull(networkAccountId, "networkAccountId cannot be null");
        conversion.externalConversionId = normalizeRequired(externalConversionId, "externalConversionId", 255);
        conversion.externalOrderId = normalizeOptional(externalOrderId, "externalOrderId", 255);
        conversion.status = status == null ? ConversionStatus.PENDING : status;
        conversion.amount = normalizeAmount(amount, "amount");
        conversion.amountCurrency = normalizeCurrency(amountCurrency);
        conversion.commissionAmount = normalizeAmount(commissionAmount, "commissionAmount");
        conversion.commissionCurrency = normalizeCurrency(commissionCurrency);
        conversion.conversionTime = conversionTime;
        conversion.subidRaw = normalizeOptional(subidRaw, "subidRaw", 1024);
        conversion.subid2Raw = normalizeOptional(subid2Raw, "subid2Raw", 1024);
        conversion.test = isTest;
        conversion.firstWebhookEventId = firstWebhookEventId;
        conversion.lastWebhookEventId = firstWebhookEventId;
        Instant at = now == null ? Instant.now() : now;
        conversion.receivedAt = at;
        conversion.lastEventAt = at;
        conversion.createdAt = at;
        conversion.updatedAt = at;
        return conversion;
    }

    public void recordEvent(UUID webhookEventId, Instant now) {
        this.lastWebhookEventId = webhookEventId;
        this.lastEventAt = now == null ? Instant.now() : now;
    }

    /**
     * Applies a platform status change. Same status is a no-op; illegal transitions
     * return false and leave the state untouched (caller records the flag/history
     * decision; the raw conversion fields stay unchanged).
     */
    public boolean changeStatus(ConversionStatus next, Instant now) {
        Objects.requireNonNull(next, "status cannot be null");
        if (next == status) {
            return false;
        }
        if (!status.canTransitionTo(next)) {
            return false;
        }
        this.status = next;
        recordEvent(this.lastWebhookEventId, now);
        return true;
    }

    /**
     * Syncs the attribution redundancy (latest attribution version) onto the
     * conversion; original conversion fields are untouched.
     */
    public void applyAttribution(
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId,
            String externalClickId,
            UUID campaignId,
            UUID adgroupId,
            UUID offerId,
            MatchStatus matchStatus,
            AttributionLevel attributionLevel,
            int attributionVersion,
            String attributionModelVersion,
            LocalDate campaignLocalDate,
            Instant now
    ) {
        this.trafficSource = trafficSource == null || trafficSource.isBlank() ? this.trafficSource : trafficSource.trim();
        this.externalAccountId = blankToNull(externalAccountId);
        this.externalCampaignId = blankToNull(externalCampaignId);
        this.externalAdgroupId = blankToNull(externalAdgroupId);
        this.externalAdId = blankToNull(externalAdId);
        this.externalClickId = blankToNull(externalClickId);
        // Google alias columns are only mirrored for the GOOGLE_ADS traffic source;
        // other sources keep their generic external_* values only (no google_ads_* mirror).
        boolean googleAds = "GOOGLE_ADS".equals(this.trafficSource);
        this.googleAdsCustomerId = googleAds ? this.externalAccountId : null;
        this.googleAdsCampaignId = googleAds ? this.externalCampaignId : null;
        this.googleAdsAdgroupId = googleAds ? this.externalAdgroupId : null;
        this.gclid = googleAds ? this.externalClickId : null;
        this.campaignId = campaignId;
        this.adgroupId = adgroupId;
        this.offerId = offerId;
        this.matchStatus = matchStatus == null ? MatchStatus.UNMATCHED : matchStatus;
        this.attributionLevel = attributionLevel == null ? AttributionLevel.NONE : attributionLevel;
        this.attributionVersion = attributionVersion;
        this.attributionModelVersion = attributionModelVersion == null ? "v1" : attributionModelVersion;
        this.campaignLocalDate = campaignLocalDate;
        this.updatedAt = now == null ? Instant.now() : now;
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

    private static String normalizeOptional(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(field + " exceeds " + maxLength + " characters");
        }
        return trimmed;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static BigDecimal normalizeAmount(BigDecimal value, String field) {
        if (value == null) {
            return null;
        }
        if (value.signum() < 0 || value.scale() > 6 || value.compareTo(MAX_AMOUNT) >= 0) {
            throw new IllegalArgumentException(field + " must be non-negative with at most 6 decimals");
        }
        return value;
    }

    private static String normalizeCurrency(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("currency must be an ISO-4217 code");
        }
        return normalized;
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

    public UUID getNetworkAccountId() {
        return networkAccountId;
    }

    public String getExternalConversionId() {
        return externalConversionId;
    }

    public String getExternalOrderId() {
        return externalOrderId;
    }

    public ConversionStatus getStatus() {
        return status;
    }

    public MatchStatus getMatchStatus() {
        return matchStatus;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getAmountCurrency() {
        return amountCurrency;
    }

    public BigDecimal getCommissionAmount() {
        return commissionAmount;
    }

    public String getCommissionCurrency() {
        return commissionCurrency;
    }

    public Instant getConversionTime() {
        return conversionTime;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public Instant getLastEventAt() {
        return lastEventAt;
    }

    public String getSubidRaw() {
        return subidRaw;
    }

    public String getSubid2Raw() {
        return subid2Raw;
    }

    public String getTrafficSource() {
        return trafficSource;
    }

    public String getExternalAccountId() {
        return externalAccountId;
    }

    public String getExternalCampaignId() {
        return externalCampaignId;
    }

    public String getExternalAdgroupId() {
        return externalAdgroupId;
    }

    public String getExternalAdId() {
        return externalAdId;
    }

    public String getExternalClickId() {
        return externalClickId;
    }

    public AttributionMethod getAttributionMethod() {
        return attributionMethod;
    }

    public String getAttributionWindow() {
        return attributionWindow;
    }

    public int getAttributionVersion() {
        return attributionVersion;
    }

    public String getAttributionModelVersion() {
        return attributionModelVersion;
    }

    public String getGoogleAdsCustomerId() {
        return googleAdsCustomerId;
    }

    public String getGoogleAdsCampaignId() {
        return googleAdsCampaignId;
    }

    public String getGoogleAdsAdgroupId() {
        return googleAdsAdgroupId;
    }

    public String getGclid() {
        return gclid;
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

    public AttributionLevel getAttributionLevel() {
        return attributionLevel;
    }

    public LocalDate getCampaignLocalDate() {
        return campaignLocalDate;
    }

    public boolean isTest() {
        return test;
    }

    public UUID getFirstWebhookEventId() {
        return firstWebhookEventId;
    }

    public UUID getLastWebhookEventId() {
        return lastWebhookEventId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setLastWebhookEventIdForAttribution(UUID lastWebhookEventId) {
        this.lastWebhookEventId = lastWebhookEventId;
    }
}
