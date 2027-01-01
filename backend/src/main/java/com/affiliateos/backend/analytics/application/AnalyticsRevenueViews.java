package com.affiliateos.backend.analytics.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Response views for the 4.10.3 revenue query API (GET /analytics/revenue).
 * Amounts are 6-digit HALF_UP strings in the original commission currency
 * (no FX conversion; rows/totals are grouped per currency and never summed
 * across currencies); counts are integers. Revenue is a commission fact, not
 * a profit measure: the note states it is not a net-profit figure and no
 * Realized Profit / net profit field exists (R3-05).
 */
public final class AnalyticsRevenueViews {

    private AnalyticsRevenueViews() {
    }

    public record Meta(
            LocalDate dateFrom,
            LocalDate dateTo,
            String groupBy,
            String currency,
            String status,
            String formulaVersion,
            String timezoneNote,
            String note,
            String disclosure,
            Instant generatedAt
    ) {
    }

    public record Row(
            String bucketKey,
            String label,
            String currency,
            String status,
            String commissionAmount,
            int count
    ) {
    }

    public record CurrencyTotal(
            String currency,
            String commissionAmount,
            int count
    ) {
    }

    public record Totals(List<CurrencyTotal> byCurrency) {
    }

    public record Forecast(
            String method,
            String currency,
            String monthToDate,
            String projectedMonthEnd,
            LocalDate asOfDate,
            LocalDate monthStart,
            LocalDate monthEnd,
            String disclaimer,
            String reason
    ) {
    }

    public record Report(
            Meta meta,
            List<Row> rows,
            Totals totals,
            Forecast forecast
    ) {
    }
}
