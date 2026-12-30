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

@Entity
@Table(name = "placements")
public class Placement {

    private static final Map<PlacementStatus, Set<PlacementStatus>> ALLOWED = Map.of(
            PlacementStatus.ACTIVE, Set.of(PlacementStatus.PAUSED, PlacementStatus.ARCHIVED),
            PlacementStatus.PAUSED, Set.of(PlacementStatus.ACTIVE, PlacementStatus.ARCHIVED),
            PlacementStatus.ARCHIVED, Set.of()
    );

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "source_id", nullable = false, updatable = false)
    private UUID sourceId;

    @Column(nullable = false, length = 160)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "placement_type", nullable = false, length = 20)
    private PlacementType placementType;

    @Column(name = "external_placement_id", length = 255)
    private String externalPlacementId;

    @Column(length = 2)
    private String country;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlacementStatus status = PlacementStatus.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Placement() {
    }

    public static Placement create(
            UUID workspaceId,
            UUID campaignId,
            UUID sourceId,
            String name,
            PlacementType placementType,
            String externalPlacementId,
            String country
    ) {
        Placement placement = new Placement();
        placement.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        placement.campaignId = Objects.requireNonNull(campaignId, "campaignId cannot be null");
        placement.sourceId = Objects.requireNonNull(sourceId, "sourceId cannot be null");
        placement.name = normalizeName(name);
        placement.placementType = Objects.requireNonNull(placementType, "placementType cannot be null");
        placement.externalPlacementId = normalizeExternal(externalPlacementId);
        placement.country = normalizeCountry(country);
        placement.status = PlacementStatus.ACTIVE;
        Instant now = Instant.now();
        placement.createdAt = now;
        placement.updatedAt = now;
        return placement;
    }

    public void update(String newName, String newExternalPlacementId, String newCountry) {
        this.name = newName == null ? this.name : normalizeName(newName);
        this.externalPlacementId = newExternalPlacementId == null ? this.externalPlacementId : normalizeExternal(newExternalPlacementId);
        this.country = newCountry == null ? this.country : normalizeCountry(newCountry);
    }

    public void changeStatus(PlacementStatus next) {
        Objects.requireNonNull(next, "status cannot be null");
        if (next == status) {
            return;
        }
        if (!ALLOWED.get(status).contains(next)) {
            throw new IllegalStateException("Invalid placement status transition");
        }
        this.status = next;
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

    private static String normalizeExternal(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > 255) {
            throw new IllegalArgumentException("externalPlacementId exceeds 255 characters");
        }
        return trimmed;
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

    public UUID getSourceId() {
        return sourceId;
    }

    public String getName() {
        return name;
    }

    public PlacementType getPlacementType() {
        return placementType;
    }

    public String getExternalPlacementId() {
        return externalPlacementId;
    }

    public String getCountry() {
        return country;
    }

    public PlacementStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
