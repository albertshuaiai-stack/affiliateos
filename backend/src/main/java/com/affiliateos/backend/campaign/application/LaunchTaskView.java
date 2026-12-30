package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.domain.LaunchTask;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public record LaunchTaskView(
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
    public static LaunchTaskView from(LaunchTask task) {
        return new LaunchTaskView(
                task.getId(),
                task.getWorkspaceId(),
                task.getCampaignId(),
                task.getAdGroupId(),
                task.getAdId(),
                task.getTrafficSource(),
                task.getTrafficSourceAccountId(),
                task.getAction().name(),
                task.getStatus().name(),
                task.getPayload() == null ? null : new LinkedHashMap<>(task.getPayload()),
                task.getPayloadDigest(),
                task.getApprovalId(),
                task.getDecisionId(),
                task.getAttempt(),
                task.getLeaseUntil(),
                task.getErrorCategory(),
                task.getErrorCode(),
                task.getErrorSummary(),
                task.getStartedAt(),
                task.getFinishedAt(),
                task.getCreatedAt(),
                task.getUpdatedAt()
        );
    }
}
