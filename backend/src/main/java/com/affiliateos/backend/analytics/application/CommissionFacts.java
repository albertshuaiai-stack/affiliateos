package com.affiliateos.backend.analytics.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One 4.7 commission fact row (view commission_facts, current state
 * projection) with dimension labels resolved for snapshotting. 4.10 reads
 * this contract read-only (design §9.4); amounts stay in the original
 * commission currency.
 */
public final class CommissionFacts {

    private CommissionFacts() {
    }

    public record Fact(
            UUID id,
            UUID offerId,
            UUID campaignId,
            UUID networkAccountId,
            BigDecimal amount,
            String currency,
            String status,
            LocalDate metricDate,
            String offerName,
            String networkLabel
    ) {
    }
}
