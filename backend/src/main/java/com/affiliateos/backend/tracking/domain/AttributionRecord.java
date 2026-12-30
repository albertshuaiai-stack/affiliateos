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

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Unified attribution record (4.6 §15.2 / global attribution model). Rows are
 * immutable apart from is_current: every rematch/rule change inserts a new
 * attribution_version and deactivates the previous row.
 */
@Entity
@Table(name = "attribution_records")
public class AttributionRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "conversion_id", nullable = false, updatable = false)
    private UUID conversionId;

    @Column(name = "network_account_id", nullable = false, updatable = false)
    private UUID networkAccountId;

    @Column(name = "traffic_source", nullable = false, length = 40)
    private String trafficSource = "GOOGLE_ADS";

    @Column(name = "external_account_id", nullable = false, length = 64)
    private String externalAccountId = "";

    @Column(name = "external_campaign_id", nullable = false, length = 64)
    private String externalCampaignId = "";

    @Column(name = "external_adgroup_id", nullable = false, length = 64)
    private String externalAdgroupId = "";

    @Column(name = "external_ad_id", nullable = false, length = 64)
    private String externalAdId = "";

    @Column(name = "external_click_id", length = 255)
    private String externalClickId;

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(name = "adgroup_id")
    private UUID adgroupId;

    @Column(name = "internal_ad_id")
    private UUID internalAdId;

    @Column(name = "offer_id")
    private UUID offerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "attribution_level", nullable = false, length = 20)
    private AttributionLevel attributionLevel = AttributionLevel.NONE;

    @Enumerated(EnumType.STRING)
    @Column(name = "attribution_status", nullable = false, length = 20)
    private AttributionStatus attributionStatus = AttributionStatus.UNMATCHED;

    @Enumerated(EnumType.STRING)
    @Column(name = "attribution_method", nullable = false, length = 40)
    private AttributionMethod attributionMethod = AttributionMethod.PLATFORM_LAST_CLICK_SUBID;

    @Column(name = "attribution_window", nullable = false, length = 20)
    private String attributionWindow = "platform";

    @Column(name = "attribution_model_version", nullable = false, length = 20)
    private String attributionModelVersion = "v1";

    @Column(name = "attribution_version", nullable = false)
    private int attributionVersion = 1;

    @Column(name = "is_current", nullable = false)
    private boolean current = true;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "adapter_params", columnDefinition = "jsonb")
    private Map<String, Object> adapterParams;

    @Column(name = "params_schema_version", length = 20)
    private String paramsSchemaVersion;

    @Column(name = "rule_version", nullable = false, length = 20)
    private String ruleVersion;

    @Column(name = "raw_subid", length = 1024)
    private String rawSubid;

    @Column(name = "raw_subid2", length = 1024)
    private String rawSubid2;

    @Column(name = "matched_at")
    private Instant matchedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AttributionRecord() {
    }

    public static AttributionRecord create(
            UUID workspaceId,
            UUID conversionId,
            UUID networkAccountId,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId,
            String externalClickId,
            UUID campaignId,
            UUID adgroupId,
            UUID internalAdId,
            UUID offerId,
            AttributionLevel attributionLevel,
            AttributionStatus attributionStatus,
            AttributionMethod attributionMethod,
            String attributionWindow,
            String attributionModelVersion,
            int attributionVersion,
            boolean current,
            String ruleVersion,
            String rawSubid,
            String rawSubid2,
            Map<String, Object> adapterParams,
            String paramsSchemaVersion,
            Instant matchedAt,
            Instant now
    ) {
        AttributionRecord record = new AttributionRecord();
        record.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        record.conversionId = Objects.requireNonNull(conversionId, "conversionId cannot be null");
        record.networkAccountId = Objects.requireNonNull(networkAccountId, "networkAccountId cannot be null");
        record.trafficSource = trafficSource == null || trafficSource.isBlank() ? "GOOGLE_ADS" : trafficSource.trim();
        record.externalAccountId = normalizeOptional(externalAccountId, "externalAccountId", 64);
        record.externalCampaignId = normalizeOptional(externalCampaignId, "externalCampaignId", 64);
        record.externalAdgroupId = normalizeOptional(externalAdgroupId, "externalAdgroupId", 64);
        record.externalAdId = normalizeOptional(externalAdId, "externalAdId", 64);
        record.externalClickId = normalizeNullable(externalClickId, "externalClickId", 255);
        record.campaignId = campaignId;
        record.adgroupId = adgroupId;
        record.internalAdId = internalAdId;
        record.offerId = offerId;
        record.attributionLevel = attributionLevel == null ? AttributionLevel.NONE : attributionLevel;
        record.attributionStatus = attributionStatus == null ? AttributionStatus.UNMATCHED : attributionStatus;
        record.attributionMethod = attributionMethod == null
                ? AttributionMethod.PLATFORM_LAST_CLICK_SUBID : attributionMethod;
        record.attributionWindow = attributionWindow == null || attributionWindow.isBlank()
                ? "platform" : attributionWindow.trim();
        record.attributionModelVersion = attributionModelVersion == null || attributionModelVersion.isBlank()
                ? "v1" : attributionModelVersion.trim();
        if (attributionVersion < 1) {
            throw new IllegalArgumentException("attributionVersion must be >= 1");
        }
        record.attributionVersion = attributionVersion;
        record.current = current;
        if (ruleVersion == null || ruleVersion.isBlank() || ruleVersion.length() > 20) {
            throw new IllegalArgumentException("ruleVersion is required (max 20 characters)");
        }
        record.ruleVersion = ruleVersion.trim();
        record.rawSubid = normalizeNullable(rawSubid, "rawSubid", 1024);
        record.rawSubid2 = normalizeNullable(rawSubid2, "rawSubid2", 1024);
        record.adapterParams = adapterParams == null ? null : new LinkedHashMap<>(adapterParams);
        record.paramsSchemaVersion = normalizeNullable(paramsSchemaVersion, "paramsSchemaVersion", 20);
        record.matchedAt = matchedAt;
        Instant at = now == null ? Instant.now() : now;
        record.createdAt = at;
        record.updatedAt = at;
        return record;
    }

    /**
     * Deactivates this row (only is_current changes; used when a new version is
     * inserted by rematch).
     */
    public void deactivate(Instant now) {
        if (!current) {
            return;
        }
        this.current = false;
        this.updatedAt = now == null ? Instant.now() : now;
    }

    private static String normalizeOptional(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return normalizeNullable(value, field, maxLength);
    }

    private static String normalizeNullable(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(field + " exceeds " + maxLength + " characters");
        }
        return trimmed;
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

    public UUID getConversionId() {
        return conversionId;
    }

    public UUID getNetworkAccountId() {
        return networkAccountId;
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

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getAdgroupId() {
        return adgroupId;
    }

    public UUID getInternalAdId() {
        return internalAdId;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public AttributionLevel getAttributionLevel() {
        return attributionLevel;
    }

    public AttributionStatus getAttributionStatus() {
        return attributionStatus;
    }

    public AttributionMethod getAttributionMethod() {
        return attributionMethod;
    }

    public String getAttributionWindow() {
        return attributionWindow;
    }

    public String getAttributionModelVersion() {
        return attributionModelVersion;
    }

    public int getAttributionVersion() {
        return attributionVersion;
    }

    public boolean isCurrent() {
        return current;
    }

    public Map<String, Object> getAdapterParams() {
        return adapterParams == null ? null : new LinkedHashMap<>(adapterParams);
    }

    public String getParamsSchemaVersion() {
        return paramsSchemaVersion;
    }

    public String getRuleVersion() {
        return ruleVersion;
    }

    public String getRawSubid() {
        return rawSubid;
    }

    public String getRawSubid2() {
        return rawSubid2;
    }

    public Instant getMatchedAt() {
        return matchedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
