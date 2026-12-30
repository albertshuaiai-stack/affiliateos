package com.affiliateos.backend.usage.application;

import java.math.BigDecimal;

public record UsageTotal(
        String metric,
        String unit,
        BigDecimal quantity,
        BigDecimal costAmount,
        String costCurrency
) {
}
