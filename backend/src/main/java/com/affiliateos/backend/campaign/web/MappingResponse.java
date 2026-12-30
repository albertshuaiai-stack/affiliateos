package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.MappingView;

import java.time.Instant;
import java.util.UUID;

public record MappingResponse(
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
    public static MappingResponse from(MappingView view) {
        return new MappingResponse(view.id(), view.trafficSource(), view.externalAccountId(),
                view.externalCampaignId(), view.externalAdgroupId(), view.externalAdId(), view.campaignId(),
                view.adgroupId(), view.adId(), view.offerId(), view.country(), view.externalStatus(),
                view.externalStatusAt(), view.lastSyncedAt(), view.mappingStatus(), view.createdAt(),
                view.updatedAt());
    }
}
