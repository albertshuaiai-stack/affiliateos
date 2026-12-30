package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.LaunchTaskView;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record LaunchTaskResponse(
        UUID id,
        UUID workspaceId,
        UUID campaignId,
        UUID adGroupId,
        UUID adId,
        String trafficSource,
        UUID trafficSourceAccountId,
        String action,
        String status,
        Map<String, Object> payload,
        String payloadDigest,
        UUID approvalId,
        UUID decisionId,
        int attempt,
        Instant leaseUntil,
        String errorCategory,
        String errorCode,
        String errorSummary,
        Instant startedAt,
        Instant finishedAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static LaunchTaskResponse from(LaunchTaskView view) {
        return new LaunchTaskResponse(
                view.id(), view.workspaceId(), view.campaignId(), view.adGroupId(), view.adId(),
                view.trafficSource(), view.trafficSourceAccountId(), view.action(), view.status(),
                view.payload(), view.payloadDigest(), view.approvalId(), view.decisionId(), view.attempt(),
                view.leaseUntil(), view.errorCategory(), view.errorCode(), view.errorSummary(),
                view.startedAt(), view.finishedAt(), view.createdAt(), view.updatedAt());
    }
}
