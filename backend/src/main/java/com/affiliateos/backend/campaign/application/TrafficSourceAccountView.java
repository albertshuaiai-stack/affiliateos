package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;

import java.time.Instant;
import java.util.UUID;

public record TrafficSourceAccountView(
        UUID id,
        UUID workspaceId,
        String trafficSource,
        String externalAccountId,
        String name,
        String currency,
        String timezone,
        String status,
        boolean adsPushEnabled,
        int tokenVersion,
        Instant lastPushAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static TrafficSourceAccountView from(TrafficSourceAccount account) {
        return new TrafficSourceAccountView(
                account.getId(),
                account.getWorkspaceId(),
                account.getTrafficSource(),
                account.getExternalAccountId(),
                account.getName(),
                account.getCurrency(),
                account.getTimezone(),
                account.getStatus().name(),
                account.isAdsPushEnabled(),
                account.getTokenVersion(),
                account.getLastPushAt(),
                account.getCreatedAt(),
                account.getUpdatedAt()
        );
    }
}
