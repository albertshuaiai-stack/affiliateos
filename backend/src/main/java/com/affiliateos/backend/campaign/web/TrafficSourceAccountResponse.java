package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.TrafficSourceAccountView;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

public record TrafficSourceAccountResponse(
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
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String token,
        Instant createdAt,
        Instant updatedAt
) {
    public static TrafficSourceAccountResponse from(TrafficSourceAccountView view, String token) {
        return new TrafficSourceAccountResponse(
                view.id(), view.workspaceId(), view.trafficSource(), view.externalAccountId(), view.name(),
                view.currency(), view.timezone(), view.status(), view.adsPushEnabled(), view.tokenVersion(),
                view.lastPushAt(), token, view.createdAt(), view.updatedAt());
    }
}
