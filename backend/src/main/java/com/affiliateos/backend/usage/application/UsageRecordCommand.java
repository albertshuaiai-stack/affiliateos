package com.affiliateos.backend.usage.application;

import com.affiliateos.backend.usage.domain.UsageSourceType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Internal usage metering command (4.12 design §9.1). Not reachable from any
 * public client endpoint: usage is recorded by internal services only
 * (4.8/4.9/4.11/4.12 or ops), never reported by end users.
 */
public record UsageRecordCommand(
        UUID workspaceId,
        String metric,
        BigDecimal quantity,
        String unit,
        Instant occurredAt,
        UsageSourceType sourceType,
        String sourceId,
        String idempotencyKey,
        BigDecimal costAmount,
        String costCurrency,
        UUID modelPricingId,
        Map<String, Object> details
) {
}
