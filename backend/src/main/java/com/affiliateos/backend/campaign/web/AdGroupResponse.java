package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.AdGroupView;

import java.time.Instant;
import java.util.UUID;

public record AdGroupResponse(
        UUID id,
        UUID campaignId,
        String name,
        String status,
        Instant createdAt,
        Instant updatedAt
) {
    public static AdGroupResponse from(AdGroupView view) {
        return new AdGroupResponse(view.id(), view.campaignId(), view.name(), view.status(),
                view.createdAt(), view.updatedAt());
    }
}
