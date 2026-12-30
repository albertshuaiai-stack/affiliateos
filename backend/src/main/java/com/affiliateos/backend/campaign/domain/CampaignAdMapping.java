package com.affiliateos.backend.campaign.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "campaign_ad_mappings")
public class CampaignAdMapping {

    private static final Pattern EXTERNAL_ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Pattern ACCOUNT_ID = Pattern.compile("^[A-Za-z0-9_-]{4,64}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "traffic_source", nullable = false, length = 40, updatable = false)
    private String trafficSource;

    @Column(name = "external_account_id", nullable = false, length = 64, updatable = false)
    private String externalAccountId;

    @Column(name = "external_campaign_id", nullable = false, length = 64, updatable = false)
    private String externalCampaignId;

    @Column(name = "external_adgroup_id", nullable = false, length = 64, updatable = false)
    private String externalAdgroupId = "";

    @Column(name = "external_ad_id", nullable = false, length = 64, updatable = false)
    private String externalAdId = "";

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "adgroup_id")
    private UUID adgroupId;

    @Column(name = "ad_id")
    private UUID adId;

    @Column(name = "offer_id", nullable = false, updatable = false)
    private UUID offerId;

    @Column(nullable = false, length = 2, updatable = false)
    private String country;

    @Column(name = "external_status", length = 30)
    private String externalStatus;

    @Column(name = "external_status_at")
    private Instant externalStatusAt;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "mapping_status", nullable = false, length = 20)
    private MappingStatus mappingStatus = MappingStatus.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CampaignAdMapping() {
    }

    public static CampaignAdMapping create(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId,
            UUID campaignId,
            UUID adgroupId,
            UUID adId,
            UUID offerId,
            String country
    ) {
        CampaignAdMapping mapping = new CampaignAdMapping();
        mapping.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        mapping.trafficSource = requireNonBlank(trafficSource, "trafficSource");
        mapping.externalAccountId = requireAccount(externalAccountId);
        mapping.externalCampaignId = requireExternal(externalCampaignId, "externalCampaignId");
        mapping.externalAdgroupId = externalAdgroupId == null ? "" : normalizeOptionalExternal(externalAdgroupId);
        mapping.externalAdId = externalAdId == null ? "" : normalizeOptionalExternal(externalAdId);
        mapping.campaignId = Objects.requireNonNull(campaignId, "campaignId cannot be null");
        mapping.offerId = Objects.requireNonNull(offerId, "offerId cannot be null");
        mapping.adgroupId = adgroupId;
        mapping.adId = adId;
        if (mapping.externalAdgroupId.isEmpty() != (adgroupId == null)) {
            throw new IllegalArgumentException("adgroup_id must be set exactly when external_adgroup_id is non-empty");
        }
        if (mapping.externalAdId.isEmpty() != (adId == null)) {
            throw new IllegalArgumentException("ad_id must be set exactly when external_ad_id is non-empty");
        }
        if (adgroupId != null && adId != null && false) {
            throw new IllegalArgumentException("unreachable");
        }
        mapping.country = requireCountry(country);
        mapping.mappingStatus = MappingStatus.ACTIVE;
        Instant now = Instant.now();
        mapping.createdAt = now;
        mapping.updatedAt = now;
        return mapping;
    }

    public void applyExternalStatus(String status, Instant externalStatusAt, Instant lastSyncedAt) {
        if (status != null && !status.isBlank()) {
            String normalized = status.trim().toUpperCase(java.util.Locale.ROOT);
            if (normalized.length() > 30) {
                throw new IllegalArgumentException("externalStatus exceeds 30 characters");
            }
            this.externalStatus = normalized;
            this.externalStatusAt = externalStatusAt;
        }
        this.lastSyncedAt = lastSyncedAt;
    }

    public void archive() {
        this.mappingStatus = MappingStatus.ARCHIVED;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static String requireAccount(String value) {
        String normalized = requireNonBlank(value, "externalAccountId");
        if (!ACCOUNT_ID.matcher(normalized).matches()) {
            throw new IllegalArgumentException("externalAccountId is invalid");
        }
        return normalized;
    }

    private static String requireExternal(String value, String field) {
        String normalized = requireNonBlank(value, field);
        if (!EXTERNAL_ID.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String normalizeOptionalExternal(String value) {
        String normalized = value.trim();
        if (normalized.isEmpty()) {
            return "";
        }
        if (!EXTERNAL_ID.matcher(normalized).matches()) {
            throw new IllegalArgumentException("external id is invalid");
        }
        return normalized;
    }

    private static String requireCountry(String value) {
        String normalized = requireNonBlank(value, "country").toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("^[A-Z]{2}$")) {
            throw new IllegalArgumentException("country must be an ISO 3166-1 alpha-2 code");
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

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getAdgroupId() {
        return adgroupId;
    }

    public UUID getAdId() {
        return adId;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public String getCountry() {
        return country;
    }

    public String getExternalStatus() {
        return externalStatus;
    }

    public Instant getExternalStatusAt() {
        return externalStatusAt;
    }

    public Instant getLastSyncedAt() {
        return lastSyncedAt;
    }

    public MappingStatus getMappingStatus() {
        return mappingStatus;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
