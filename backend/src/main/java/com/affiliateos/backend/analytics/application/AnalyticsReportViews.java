package com.affiliateos.backend.analytics.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Read-only response views for the 4.10.4 query APIs (overview / timeseries /
 * performance). Money amounts and ratios are 6-digit HALF_UP strings (no float
 * in transit); counts are integers. Every KPI is computed per (single)
 * currency - currency buckets must never be summed across currencies.
 * R3-05: responses expose the contribution margin (estimate) only, with a
 * disclosure stating it is NOT net profit and excludes other costs; the names
 * Realized Profit / net profit never appear (the negation sentence is the only
 * permitted mention).
 */
public final class AnalyticsReportViews {

    private AnalyticsReportViews() {
    }

    public record Freshness(
            UUID lastRefreshRunId,
            Instant lastSuccessAt,
            LocalDate maxMetricDate
    ) {
    }

    public record Meta(
            LocalDate dateFrom,
            LocalDate dateTo,
            String currency,
            Instant generatedAt,
            Freshness freshness,
            String formulaVersion,
            String timezoneNote,
            String dataState,
            List<String> flags,
            String disclosure
    ) {
    }

    public record Conversions(
            int approved,
            int pending,
            int rejected,
            int reversed
    ) {
    }

    public record Commission(
            String approved,
            String pending,
            String rejected,
            String reversed
    ) {
    }

    public record Unmatched(
            int conversions,
            String commission
    ) {
    }

    public record Totals(
            long impressions,
            long clicks,
            String cost,
            Conversions conversions,
            Commission commission,
            Unmatched unmatched
    ) {
    }

    public record Kpis(
            String ctr,
            String cvr,
            String cpa,
            String epc,
            String roas,
            String roi,
            String contributionMargin
    ) {
    }

    public record CurrencyBreakdown(
            String currency,
            Totals totals,
            Kpis kpis
    ) {
    }

    public record Overview(
            Meta meta,
            Totals totals,
            Kpis kpis,
            List<CurrencyBreakdown> byCurrency
    ) {
    }

    public record Point(
            LocalDate bucketStart,
            LocalDate bucketEnd,
            Object value,
            String currency
    ) {
    }

    public record Timeseries(
            Meta meta,
            List<Point> points
    ) {
    }

    public record Key(
            String id,
            String label,
            String type
    ) {
    }

    public record Measures(
            long impressions,
            long clicks,
            String cost,
            Conversions conversions,
            Commission commission
    ) {
    }

    public record PerformanceRow(
            Key key,
            String currency,
            Measures measures,
            Kpis kpis
    ) {
    }

    public record Performance(
            Meta meta,
            List<PerformanceRow> rows,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }
}
