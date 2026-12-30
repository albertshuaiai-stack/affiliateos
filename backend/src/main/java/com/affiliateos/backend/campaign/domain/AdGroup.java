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
@Table(name = "ad_groups")
public class AdGroup {

    private static final Map<AdGroupStatus, Set<AdGroupStatus>> ALLOWED = Map.of(
            AdGroupStatus.DRAFT, Set.of(AdGroupStatus.ARCHIVED),
            AdGroupStatus.ACTIVE, Set.of(AdGroupStatus.PAUSED, AdGroupStatus.ARCHIVED),
            AdGroupStatus.PAUSED, Set.of(AdGroupStatus.ACTIVE, AdGroupStatus.ARCHIVED),
            AdGroupStatus.ARCHIVED, Set.of()
    );

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(nullable = false, length = 160)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AdGroupStatus status = AdGroupStatus.DRAFT;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AdGroup() {
    }

    public static AdGroup create(UUID workspaceId, UUID campaignId, String name) {
        AdGroup adGroup = new AdGroup();
        adGroup.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        adGroup.campaignId = Objects.requireNonNull(campaignId, "campaignId cannot be null");
        adGroup.name = normalizeName(name);
        adGroup.status = AdGroupStatus.DRAFT;
        Instant now = Instant.now();
        adGroup.createdAt = now;
        adGroup.updatedAt = now;
        return adGroup;
    }

    public void rename(String newName) {
        this.name = normalizeName(newName);
    }

    public void changeStatus(AdGroupStatus next) {
        Objects.requireNonNull(next, "status cannot be null");
        if (next == status) {
            return;
        }
        if (!ALLOWED.get(status).contains(next)) {
            throw new IllegalStateException("Invalid ad group status transition");
        }
        this.status = next;
    }

    public void activateOnLaunchResult() {
        if (status == AdGroupStatus.DRAFT) {
            this.status = AdGroupStatus.ACTIVE;
            return;
        }
        if (status != AdGroupStatus.ACTIVE) {
            throw new IllegalStateException("Ad group cannot be activated in status " + status);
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

    public String getName() {
        return name;
    }

    public AdGroupStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
