package com.affiliateos.backend.usage.application;

import java.math.BigDecimal;

public record UsageSeriesPoint(
        String bucket,
        String metric,
        String unit,
        BigDecimal quantity,
        BigDecimal costAmount,
        String costCurrency
) {
}
