package com.affiliateos.backend.campaign.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record SubmitLaunchResultRequest(
        String claimToken,
        Boolean success,
        String externalAccountId,
        String externalCampaignId,
        List<AdGroupBindingRequest> externalAdGroups,
        List<AdBindingRequest> externalAds,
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
    public record AdGroupBindingRequest(UUID adGroupId, String externalAdGroupId) {
    }

    public record AdBindingRequest(UUID adId, String externalAdId) {
    }
}
