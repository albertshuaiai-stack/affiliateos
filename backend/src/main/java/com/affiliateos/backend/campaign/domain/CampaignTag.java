package com.affiliateos.backend.campaign.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "campaign_tags")
public class CampaignTag {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(nullable = false, length = 40, updatable = false)
    private String tag;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CampaignTag() {
    }

    public static CampaignTag create(UUID workspaceId, UUID campaignId, String tag) {
        CampaignTag entity = new CampaignTag();
        entity.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        entity.campaignId = Objects.requireNonNull(campaignId, "campaignId cannot be null");
        entity.tag = normalize(tag);
        entity.createdAt = Instant.now();
        return entity;
    }

    public static String normalize(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("tag is required");
        }
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        if (trimmed.length() > 40 || !trimmed.matches("^[a-z0-9_-]{1,40}$")) {
            throw new IllegalArgumentException("tag must match ^[a-z0-9_-]{1,40}$");
        }
        return trimmed;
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

    public String getTag() {
        return tag;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
