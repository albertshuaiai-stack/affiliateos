package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.PlacementView;

import java.time.Instant;
import java.util.UUID;

public record PlacementResponse(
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
    public static PlacementResponse from(PlacementView view) {
        return new PlacementResponse(
                view.id(), view.workspaceId(), view.campaignId(), view.sourceId(), view.sourceCode(),
                view.name(), view.placementType(), view.externalPlacementId(), view.country(),
                view.status(), view.createdAt(), view.updatedAt());
    }
}
