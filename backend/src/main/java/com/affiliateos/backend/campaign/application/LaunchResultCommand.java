package com.affiliateos.backend.campaign.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record LaunchResultCommand(
        String claimToken,
        Boolean success,
        String externalAccountId,
        String externalCampaignId,
        List<AdGroupBinding> externalAdGroups,
        List<AdBinding> externalAds,
        String finalUrl,
        String trackingTemplate,
        Map<String, Object> requestSummary,
        Map<String, Object> responseSummary,
        Integer httpStatus,
        String errorCategory,
        String errorCode,
        String errorSummary,
        String rawHash,
        String startedAt,
        String finishedAt
) {
    public record AdGroupBinding(UUID adGroupId, String externalAdGroupId) {
    }

    public record AdBinding(UUID adId, String externalAdId) {
    }
}
