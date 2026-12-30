package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.CampaignView;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CampaignResponse(
        UUID id,
        UUID workspaceId,
        UUID trafficSourceId,
        String trafficSourceCode,
        UUID offerId,
        String offerName,
        String name,
        String code,
        String description,
        String status,
        String country,
        String language,
        BigDecimal dailyBudget,
        String budgetCurrency,
        String targetType,
        BigDecimal targetValue,
        LocalDate startDate,
        LocalDate endDate,
        boolean autoTagging,
        List<String> tags,
        List<AdGroupResponse> adGroups,
        Instant createdAt,
        Instant updatedAt
) {
    public static CampaignResponse from(CampaignView view) {
        return new CampaignResponse(
                view.id(),
                view.workspaceId(),
                view.trafficSourceId(),
                view.trafficSourceCode(),
                view.offerId(),
                view.offerName(),
                view.name(),
                view.code(),
                view.description(),
                view.status(),
                view.country(),
                view.language(),
                view.dailyBudget(),
                view.budgetCurrency(),
                view.targetType(),
                view.targetValue(),
                view.startDate(),
                view.endDate(),
                view.autoTagging(),
                view.tags(),
                view.adGroups().stream().map(AdGroupResponse::from).toList(),
                view.createdAt(),
                view.updatedAt()
        );
    }
}
