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
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "tracking_links")
public class TrackingLink {

    private static final Pattern SHORT_CODE = Pattern.compile("^[A-Za-z0-9_-]{4,16}$");
    private static final Pattern UTM = Pattern.compile("^[A-Za-z0-9._~-]*$");
    private static final Map<TrackingLinkStatus, Set<TrackingLinkStatus>> ALLOWED = Map.of(
            TrackingLinkStatus.ACTIVE, Set.of(TrackingLinkStatus.DISABLED, TrackingLinkStatus.ARCHIVED),
            TrackingLinkStatus.DISABLED, Set.of(TrackingLinkStatus.ACTIVE, TrackingLinkStatus.ARCHIVED),
            TrackingLinkStatus.ARCHIVED, Set.of()
    );

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "offer_id")
    private UUID offerId;

    @Column(name = "placement_id")
    private UUID placementId;

    @Column(name = "traffic_source_id")
    private UUID trafficSourceId;

    @Column(name = "destination_url", nullable = false, length = 2048)
    private String destinationUrl;

    @Column(name = "utm_source", length = 200)
    private String utmSource;

    @Column(name = "utm_medium", length = 200)
    private String utmMedium;

    @Column(name = "utm_campaign", length = 200)
    private String utmCampaign;

    @Column(name = "utm_content", length = 200)
    private String utmContent;

    @Column(name = "utm_term", length = 200)
    private String utmTerm;

    @Column(name = "short_code", nullable = false, length = 16, updatable = false)
    private String shortCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TrackingLinkStatus status = TrackingLinkStatus.ACTIVE;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TrackingLink() {
    }

    public static TrackingLink create(
            UUID workspaceId,
            UUID campaignId,
            UUID offerId,
            UUID placementId,
            UUID trafficSourceId,
            String destinationUrl,
            String utmSource,
            String utmMedium,
            String utmCampaign,
            String utmContent,
            String utmTerm,
            String shortCode,
            UUID createdBy
    ) {
        TrackingLink link = new TrackingLink();
        link.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        link.campaignId = Objects.requireNonNull(campaignId, "campaignId cannot be null");
        link.offerId = offerId;
        link.placementId = placementId;
        link.trafficSourceId = trafficSourceId;
        link.destinationUrl = normalizeDestination(destinationUrl);
        link.utmSource = normalizeUtm(utmSource, "utmSource");
        link.utmMedium = normalizeUtm(utmMedium, "utmMedium");
        link.utmCampaign = normalizeUtm(utmCampaign, "utmCampaign");
        link.utmContent = normalizeUtm(utmContent, "utmContent");
        link.utmTerm = normalizeUtm(utmTerm, "utmTerm");
        link.shortCode = normalizeShortCode(shortCode);
        link.status = TrackingLinkStatus.ACTIVE;
        link.createdBy = createdBy;
        Instant now = Instant.now();
        link.createdAt = now;
        link.updatedAt = now;
        return link;
    }

    public void update(
            String newDestinationUrl,
            String newUtmSource,
            String newUtmMedium,
            String newUtmCampaign,
            String newUtmContent,
            String newUtmTerm,
            TrackingLinkStatus newStatus
    ) {
        if (newDestinationUrl != null) {
            this.destinationUrl = normalizeDestination(newDestinationUrl);
        }
        if (newUtmSource != null) {
            this.utmSource = normalizeUtm(newUtmSource, "utmSource");
        }
        if (newUtmMedium != null) {
            this.utmMedium = normalizeUtm(newUtmMedium, "utmMedium");
        }
        if (newUtmCampaign != null) {
            this.utmCampaign = normalizeUtm(newUtmCampaign, "utmCampaign");
        }
        if (newUtmContent != null) {
            this.utmContent = normalizeUtm(newUtmContent, "utmContent");
        }
        if (newUtmTerm != null) {
            this.utmTerm = normalizeUtm(newUtmTerm, "utmTerm");
        }
        if (newStatus != null) {
            changeStatus(newStatus);
        }
    }

    public void changeStatus(TrackingLinkStatus next) {
        Objects.requireNonNull(next, "status cannot be null");
        if (next == status) {
            return;
        }
        if (!ALLOWED.get(status).contains(next)) {
            throw new IllegalStateException("Invalid tracking link status transition");
        }
        this.status = next;
    }

    private static String normalizeDestination(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("destinationUrl is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > 2048 || !trimmed.matches("(?i)^https?://.*")) {
            throw new IllegalArgumentException("destinationUrl must be http(s) and at most 2048 characters");
        }
        return trimmed;
    }

    private static String normalizeUtm(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > 200 || !UTM.matcher(trimmed).matches()) {
            throw new IllegalArgumentException(field + " is invalid (at most 200 characters of A-Z a-z 0-9 . _ ~ -)");
        }
        return trimmed;
    }

    private static String normalizeShortCode(String value) {
        if (value == null || !SHORT_CODE.matcher(value.trim()).matches()) {
            throw new IllegalArgumentException("shortCode must match ^[A-Za-z0-9_-]{4,16}$");
        }
        return value.trim();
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

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public UUID getPlacementId() {
        return placementId;
    }

    public UUID getTrafficSourceId() {
        return trafficSourceId;
    }

    public String getDestinationUrl() {
        return destinationUrl;
    }

    public String getUtmSource() {
        return utmSource;
    }

    public String getUtmMedium() {
        return utmMedium;
    }

    public String getUtmCampaign() {
        return utmCampaign;
    }

    public String getUtmContent() {
        return utmContent;
    }

    public String getUtmTerm() {
        return utmTerm;
    }

    public String getShortCode() {
        return shortCode;
    }

    public TrackingLinkStatus getStatus() {
        return status;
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
