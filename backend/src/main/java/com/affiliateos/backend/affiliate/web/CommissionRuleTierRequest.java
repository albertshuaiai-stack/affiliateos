package com.affiliateos.backend.affiliate.web;

import java.math.BigDecimal;

public record CommissionRuleTierRequest(
        Integer tierOrder,
        BigDecimal fromAmount,
        BigDecimal toAmount,
        BigDecimal rate
) {
}
