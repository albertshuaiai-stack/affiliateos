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
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "campaign_offers")
public class CampaignOffer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "offer_id", nullable = false, updatable = false)
    private UUID offerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CampaignOfferRole role = CampaignOfferRole.PRIMARY;

    @Column(length = 2)
    private String country;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CampaignOfferStatus status = CampaignOfferStatus.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CampaignOffer() {
    }

    public static CampaignOffer createPrimary(
            UUID workspaceId,
            UUID campaignId,
            UUID offerId,
            String country
    ) {
        CampaignOffer link = new CampaignOffer();
        link.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        link.campaignId = Objects.requireNonNull(campaignId, "campaignId cannot be null");
        link.offerId = Objects.requireNonNull(offerId, "offerId cannot be null");
        link.role = CampaignOfferRole.PRIMARY;
        link.country = normalizeCountry(country);
        link.status = CampaignOfferStatus.ACTIVE;
        Instant now = Instant.now();
        link.createdAt = now;
        link.updatedAt = now;
        return link;
    }

    public void archive() {
        this.status = CampaignOfferStatus.ARCHIVED;
    }

    private static String normalizeCountry(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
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

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public CampaignOfferRole getRole() {
        return role;
    }

    public String getCountry() {
        return country;
    }

    public CampaignOfferStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
