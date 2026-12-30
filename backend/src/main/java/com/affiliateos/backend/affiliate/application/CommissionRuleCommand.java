package com.affiliateos.backend.affiliate.application;

import java.math.BigDecimal;
import java.util.List;

public record CommissionRuleCommand(
        String ruleType,
        BigDecimal rate,
        String currency,
        String effectiveFrom,
        String effectiveTo,
        List<TierInput> tiers
) {
    public record TierInput(
            Integer tierOrder,
            BigDecimal fromAmount,
            BigDecimal toAmount,
            BigDecimal rate
    ) {
    }
}
