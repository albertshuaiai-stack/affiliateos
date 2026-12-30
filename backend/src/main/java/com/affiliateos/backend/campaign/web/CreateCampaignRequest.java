package com.affiliateos.backend.campaign.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CreateCampaignRequest(
        @NotNull
        UUID offerId,
        @NotBlank
        @Size(max = 160)
        String name,
        @Size(max = 60)
        String code,
        @Size(max = 2000)
        String description,
        @NotBlank
        String country,
        @Size(max = 10)
        String language,
        BigDecimal dailyBudget,
        String budgetCurrency,
        String targetType,
        BigDecimal targetValue,
        String startDate,
        String endDate,
        List<String> tags,
        @Size(max = 160)
        String adGroupName,
        String trafficSourceCode
) {
}
