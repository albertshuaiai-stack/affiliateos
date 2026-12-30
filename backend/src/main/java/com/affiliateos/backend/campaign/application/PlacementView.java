package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.domain.Placement;

import java.time.Instant;
import java.util.UUID;

public record PlacementView(
        UUID id,
        UUID workspaceId,
        UUID campaignId,
        UUID sourceId,
        String sourceCode,
        String name,
        String placementType,
        String externalPlacementId,
        String country,
        String status,
        Instant createdAt,
        Instant updatedAt
) {
    public static PlacementView from(Placement placement, String sourceCode) {
        return new PlacementView(
                placement.getId(),
                placement.getWorkspaceId(),
                placement.getCampaignId(),
                placement.getSourceId(),
                sourceCode,
                placement.getName(),
                placement.getPlacementType().name(),
                placement.getExternalPlacementId(),
                placement.getCountry(),
                placement.getStatus().name(),
                placement.getCreatedAt(),
                placement.getUpdatedAt()
        );
    }
}
