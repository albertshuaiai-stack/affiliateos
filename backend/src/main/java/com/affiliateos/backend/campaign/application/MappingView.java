package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.domain.CampaignAdMapping;

import java.time.Instant;
import java.util.UUID;

public record MappingView(
        UUID id,
        String trafficSource,
        String externalAccountId,
        String externalCampaignId,
        String externalAdgroupId,
        String externalAdId,
        UUID campaignId,
        UUID adgroupId,
        UUID adId,
        UUID offerId,
        String country,
        String externalStatus,
        Instant externalStatusAt,
        Instant lastSyncedAt,
        String mappingStatus,
        Instant createdAt,
        Instant updatedAt
) {
    public static MappingView from(CampaignAdMapping mapping) {
        return new MappingView(
                mapping.getId(),
                mapping.getTrafficSource(),
                mapping.getExternalAccountId(),
                mapping.getExternalCampaignId(),
                mapping.getExternalAdgroupId(),
                mapping.getExternalAdId(),
                mapping.getCampaignId(),
                mapping.getAdgroupId(),
                mapping.getAdId(),
                mapping.getOfferId(),
                mapping.getCountry(),
                mapping.getExternalStatus(),
                mapping.getExternalStatusAt(),
                mapping.getLastSyncedAt(),
                mapping.getMappingStatus().name(),
                mapping.getCreatedAt(),
                mapping.getUpdatedAt()
        );
    }
}
