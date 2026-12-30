package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.domain.AdGroup;

import java.time.Instant;
import java.util.UUID;

public record AdGroupView(
        UUID id,
        UUID workspaceId,
        UUID campaignId,
        String name,
        String status,
        Instant createdAt,
        Instant updatedAt
) {
    public static AdGroupView from(AdGroup adGroup) {
        return new AdGroupView(
                adGroup.getId(),
                adGroup.getWorkspaceId(),
                adGroup.getCampaignId(),
                adGroup.getName(),
                adGroup.getStatus().name(),
                adGroup.getCreatedAt(),
                adGroup.getUpdatedAt()
        );
    }
}
