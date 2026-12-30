package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.TrackingLinkView;

import java.time.Instant;
import java.util.UUID;

public record TrackingLinkResponse(
        UUID id,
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
        String shortPath,
        String finalUrl,
        String status,
        Instant createdAt,
        Instant updatedAt
) {
    public static TrackingLinkResponse from(TrackingLinkView view) {
        return new TrackingLinkResponse(
                view.id(), view.workspaceId(), view.campaignId(), view.offerId(), view.placementId(),
                view.trafficSourceId(), view.destinationUrl(), view.utmSource(), view.utmMedium(),
                view.utmCampaign(), view.utmContent(), view.utmTerm(), view.shortCode(), view.shortPath(),
                view.finalUrl(), view.status(), view.createdAt(), view.updatedAt());
    }
}
