package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.domain.Campaign;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CampaignView(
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
        List<AdGroupView> adGroups,
        Instant createdAt,
        Instant updatedAt
) {
    public static CampaignView from(
            Campaign campaign,
            String trafficSourceCode,
            String offerName,
            List<String> tags,
            List<AdGroupView> adGroups
    ) {
        return new CampaignView(
                campaign.getId(),
                campaign.getWorkspaceId(),
                campaign.getTrafficSourceId(),
                trafficSourceCode,
                campaign.getOfferId(),
                offerName,
                campaign.getName(),
                campaign.getCode(),
                campaign.getDescription(),
                campaign.getStatus().name(),
                campaign.getCountry(),
                campaign.getLanguage(),
                campaign.getDailyBudget(),
                campaign.getBudgetCurrency(),
                campaign.getTargetType().name(),
                campaign.getTargetValue(),
                campaign.getStartDate(),
                campaign.getEndDate(),
                campaign.isAutoTagging(),
                tags,
                adGroups,
                campaign.getCreatedAt(),
                campaign.getUpdatedAt()
        );
    }
}
