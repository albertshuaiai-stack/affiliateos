package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.MetricAnomaly;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * Anomaly response view (4.10.5). observed/base/deviation are 6-digit
 * HALF_UP strings (consistent with the report/export numeric serialization).
 */
public record AnalyticsAnomalyView(
        UUID anomalyId,
        String ruleCode,
        String metricCode,
        LocalDate metricDate,
        String scopeKey,
        Map<String, Object> scope,
        String observedValue,
        String baselineValue,
        String deviationRatio,
        String severity,
        String currency,
        String status,
        UUID acknowledgedBy,
        Instant acknowledgedAt,
        UUID resolvedBy,
        Instant resolvedAt,
        String note,
        Instant detectedAt,
        Instant createdAt,
        Instant updatedAt
) {

    public static AnalyticsAnomalyView from(MetricAnomaly anomaly) {
        return new AnalyticsAnomalyView(
                anomaly.getId(), anomaly.getRuleCode(), anomaly.getMetricCode(),
                anomaly.getMetricDate(), anomaly.getScopeKey(), anomaly.getScope(),
                fmt(anomaly.getObservedValue()), fmt(anomaly.getBaselineValue()),
                fmt(anomaly.getDeviationRatio()),
                anomaly.getSeverity() == null ? null : anomaly.getSeverity().name(),
                anomaly.getCurrency(),
                anomaly.getStatus() == null ? null : anomaly.getStatus().name(),
                anomaly.getAcknowledgedBy(), anomaly.getAcknowledgedAt(),
                anomaly.getResolvedBy(), anomaly.getResolvedAt(),
                anomaly.getNote(), anomaly.getDetectedAt(),
                anomaly.getCreatedAt(), anomaly.getUpdatedAt());
    }

    private static String fmt(BigDecimal value) {
        return value == null ? null : value.setScale(6, RoundingMode.HALF_UP).toPlainString();
    }
}
