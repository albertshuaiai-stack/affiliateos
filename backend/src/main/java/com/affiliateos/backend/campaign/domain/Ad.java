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
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "ads")
public class Ad {

    private static final Map<AdStatus, Set<AdStatus>> ALLOWED = Map.of(
            AdStatus.DRAFT, Set.of(AdStatus.ARCHIVED),
            AdStatus.ACTIVE, Set.of(AdStatus.PAUSED, AdStatus.ARCHIVED),
            AdStatus.PAUSED, Set.of(AdStatus.ACTIVE, AdStatus.ARCHIVED),
            AdStatus.ARCHIVED, Set.of()
    );

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "adgroup_id", nullable = false, updatable = false)
    private UUID adgroupId;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(name = "content_asset_id")
    private UUID contentAssetId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AdStatus status = AdStatus.DRAFT;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Ad() {
    }

    public static Ad create(
            UUID workspaceId,
            UUID campaignId,
            UUID adgroupId,
            String name,
            UUID contentAssetId
    ) {
        Ad ad = new Ad();
        ad.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        ad.campaignId = Objects.requireNonNull(campaignId, "campaignId cannot be null");
        ad.adgroupId = Objects.requireNonNull(adgroupId, "adgroupId cannot be null");
        ad.name = normalizeName(name);
        ad.contentAssetId = contentAssetId;
        ad.status = AdStatus.DRAFT;
        Instant now = Instant.now();
        ad.createdAt = now;
        ad.updatedAt = now;
        return ad;
    }

    public void rename(String newName) {
        this.name = normalizeName(newName);
    }

    public void changeStatus(AdStatus next) {
        Objects.requireNonNull(next, "status cannot be null");
        if (next == status) {
            return;
        }
        if (!ALLOWED.get(status).contains(next)) {
            throw new IllegalStateException("Invalid ad status transition");
        }
        this.status = next;
    }

    public void activateOnLaunchResult() {
        if (status == AdStatus.DRAFT) {
            this.status = AdStatus.ACTIVE;
            return;
        }
        if (status != AdStatus.ACTIVE) {
            throw new IllegalStateException("Ad cannot be activated in status " + status);
        }
    }

    private static String normalizeName(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > 160) {
            throw new IllegalArgumentException("name exceeds 160 characters");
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

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getAdgroupId() {
        return adgroupId;
    }

    public String getName() {
        return name;
    }

    public UUID getContentAssetId() {
        return contentAssetId;
    }

    public AdStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
