package com.affiliateos.backend.analytics.application;

import java.time.LocalDate;
import java.util.Map;

/**
 * Validated export parameters (4.10 §5.1 params whitelist, Phase A):
 * dateFrom + dateTo required (<= 366 days, inclusive; metric_date) and an
 * optional 3-letter currency. groupBy/filters are not supported in Phase A
 * (the export writes raw daily_metrics / campaign_metrics rows including the
 * metric_date column) and are rejected by the request validation.
 */
public record ExportParams(LocalDate dateFrom, LocalDate dateTo, String currency) {

    public static final int MAX_RANGE_DAYS = 366;

    public static ExportParams from(Map<String, Object> params) {
        if (params == null) {
            throw new InvalidAnalyticsRequestException("params is required.");
        }
        Object rawFrom = params.get("dateFrom");
        Object rawTo = params.get("dateTo");
        if (!(rawFrom instanceof String fromText) || !(rawTo instanceof String toText)) {
            throw new InvalidAnalyticsRequestException("dateFrom and dateTo are required.");
        }
        LocalDate from;
        LocalDate to;
        try {
            from = LocalDate.parse(fromText.trim());
            to = LocalDate.parse(toText.trim());
        } catch (RuntimeException exception) {
            throw new InvalidAnalyticsRequestException("dateFrom/dateTo must be ISO dates.");
        }
        if (from.isAfter(to)) {
            throw new InvalidAnalyticsRequestException("dateFrom must not be after dateTo.");
        }
        if (java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
            throw new InvalidAnalyticsRequestException("Date range must not exceed 366 days.");
        }
        Object rawCurrency = params.get("currency");
        String currency = null;
        if (rawCurrency != null) {
            if (!(rawCurrency instanceof String currencyText)) {
                throw new InvalidAnalyticsRequestException("currency is invalid.");
            }
            currency = currencyText.trim().toUpperCase(java.util.Locale.ROOT);
            if (!currency.matches("^[A-Z]{3}$")) {
                throw new InvalidAnalyticsRequestException("currency is invalid.");
            }
        }
        return new ExportParams(from, to, currency);
    }
}
