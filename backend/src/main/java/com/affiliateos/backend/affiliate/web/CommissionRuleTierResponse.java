package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.CommissionRuleView;

import java.math.BigDecimal;

public record CommissionRuleTierResponse(
        int tierOrder,
        BigDecimal fromAmount,
        BigDecimal toAmount,
        BigDecimal rate
) {
    public static CommissionRuleTierResponse from(CommissionRuleView.TierView tier) {
        return new CommissionRuleTierResponse(
                tier.tierOrder(),
                tier.fromAmount(),
                tier.toAmount(),
                tier.rate()
        );
    }
}
