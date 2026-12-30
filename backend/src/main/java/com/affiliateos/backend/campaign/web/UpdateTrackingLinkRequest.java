package com.affiliateos.backend.campaign.web;

public record UpdateTrackingLinkRequest(
        String destinationUrl,
        String utmSource,
        String utmMedium,
        String utmCampaign,
        String utmContent,
        String utmTerm,
        String status
) {
}
