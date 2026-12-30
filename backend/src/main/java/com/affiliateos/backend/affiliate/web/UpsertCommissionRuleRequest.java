package com.affiliateos.backend.affiliate.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record UpsertCommissionRuleRequest(
        @NotBlank
        String ruleType,
        BigDecimal rate,
        @NotBlank
        String currency,
        @NotBlank
        String effectiveFrom,
        String effectiveTo,
        @Size(max = 20)
        List<CommissionRuleTierRequest> tiers
) {
}
