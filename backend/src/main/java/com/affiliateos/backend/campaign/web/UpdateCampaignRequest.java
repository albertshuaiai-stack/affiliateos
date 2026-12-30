package com.affiliateos.backend.campaign.web;

import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record UpdateCampaignRequest(
        @Size(max = 160)
        String name,
        @Size(max = 2000)
        String description,
        BigDecimal dailyBudget,
        String budgetCurrency,
        String targetType,
        BigDecimal targetValue,
        String startDate,
        String endDate,
        List<String> tags
) {
}
