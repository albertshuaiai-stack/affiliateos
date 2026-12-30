package com.affiliateos.backend.campaign.web;

import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

public record CreateTrackingLinkRequest(
        @NotBlank
        String destinationUrl,
        UUID placementId,
        UUID trafficSourceId,
        String utmSource,
        String utmMedium,
        String utmCampaign,
        String utmContent,
        String utmTerm
) {
}
