package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.domain.TrackingLink;

import java.time.Instant;
import java.util.UUID;

public record TrackingLinkView(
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
    public static TrackingLinkView from(TrackingLink link) {
        return new TrackingLinkView(
                link.getId(),
                link.getWorkspaceId(),
                link.getCampaignId(),
                link.getOfferId(),
                link.getPlacementId(),
                link.getTrafficSourceId(),
                link.getDestinationUrl(),
                link.getUtmSource(),
                link.getUtmMedium(),
                link.getUtmCampaign(),
                link.getUtmContent(),
                link.getUtmTerm(),
                link.getShortCode(),
                "/api/v1/t/" + link.getShortCode(),
                buildFinalUrl(link),
                link.getStatus().name(),
                link.getCreatedAt(),
                link.getUpdatedAt()
        );
    }

    /**
     * Appends the configured UTM parameters to the stored destination URL without
     * overriding parameters that are already present (deterministic order:
     * source, medium, campaign, content, term).
     */
    public static String buildFinalUrl(TrackingLink link) {
        String base = link.getDestinationUrl();
        String separator = base.contains("?") ? (base.endsWith("?") || base.endsWith("&") ? "" : "&") : "?";
        StringBuilder url = new StringBuilder(base);
        appendUtm(url, separator, "utm_source", link.getUtmSource());
        appendUtm(url, "&", "utm_medium", link.getUtmMedium());
        appendUtm(url, "&", "utm_campaign", link.getUtmCampaign());
        appendUtm(url, "&", "utm_content", link.getUtmContent());
        appendUtm(url, "&", "utm_term", link.getUtmTerm());
        return url.toString();
    }

    private static void appendUtm(StringBuilder url, String separator, String name, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        String current = url.toString();
        if (current.contains("?" + name + "=") || current.contains("&" + name + "=")) {
            return;
        }
        url.append(separator).append(name).append('=').append(value);
    }
}
