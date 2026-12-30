package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.AdsFrontIntegrationService.ClaimResult;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record LaunchTaskClaimResponse(
        UUID taskId,
        String claimToken,
        Instant leaseUntil,
        int attempt,
        String action,
        UUID campaignId,
        UUID trafficSourceAccountId,
        Map<String, Object> payload,
        String payloadDigest
) {
    public static LaunchTaskClaimResponse from(ClaimResult result) {
        return new LaunchTaskClaimResponse(
                result.task().id(), result.claimToken(), result.task().leaseUntil(), result.task().attempt(),
                result.task().action(), result.task().campaignId(), result.task().trafficSourceAccountId(),
                result.task().payload(), result.task().payloadDigest());
    }
}
