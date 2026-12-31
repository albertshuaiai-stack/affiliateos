package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.AnomalySeverity;
import com.affiliateos.backend.analytics.domain.AnomalyStatus;
import com.affiliateos.backend.analytics.domain.DailyMetric;
import com.affiliateos.backend.analytics.domain.MetricAnomaly;
import com.affiliateos.backend.analytics.infrastructure.DailyMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.MetricAnomalyRepository;
import com.affiliateos.backend.analytics.infrastructure.TrackingFactsQuery;
import com.affiliateos.backend.analytics.infrastructure.TrackingFactsQuery.SourceFreshness;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Deterministic anomaly rules (4.10 §7 / §10.1 / §3.3.5), evaluated for one
 * metric day right after that day is materialized by a refresh. Phase A rules
 * (workspace x metric_date x currency, scope_key "currency:{CCY}"):
 * <ul>
 *   <li>REVENUE_DROP (metric commission_approved): day's normalized approved
 *       commission vs the average of the prior 7 days (at least 3 days with
 *       data): drop >= 30% =&gt; MEDIUM, >= 50% =&gt; HIGH; baseline 0 =&gt;
 *       no finding;</li>
 *   <li>SPEND_SPIKE (metric cost_amount): cost >= 2x the prior 7-day average
 *       (>= 3 days): &gt;= 2x =&gt; MEDIUM, &gt;= 3x =&gt; HIGH;</li>
 *   <li>ZERO_CONVERSION (metric conversions_approved): clicks &gt; 100 and
 *       approved conversions = 0: MEDIUM (clicks &gt;= 500 =&gt; HIGH);</li>
 *   <li>MISSING_FX (metric commission_approved): the day's row carries the
 *       FX_MISSING flag (commission not normalized) =&gt; HIGH;</li>
 *   <li>STALE_SOURCE (metric cost_amount, workspace scope ""): the 4.6 cost or
 *       conversion source is stale (last write older than the freshness
 *       thresholds / missing) =&gt; MEDIUM.</li>
 * </ul>
 * A rule/metric/day/scope has at most one non-terminal row: re-evaluation
 * updates observed/baseline/deviation/severity in place; a finding that
 * reappears after RESOLVED/DISMISSED creates a new row. Anomalies that no
 * longer trigger are not auto-resolved in Phase A (re-evaluation leaves the
 * open row as-is; resolve/dismiss are manual).
 */
@Service
public class AnalyticsAnomalyDetectionService {

    public static final String RULE_REVENUE_DROP = "REVENUE_DROP";
    public static final String RULE_SPEND_SPIKE = "SPEND_SPIKE";
    public static final String RULE_ZERO_CONVERSION = "ZERO_CONVERSION";
    public static final String RULE_MISSING_FX = "MISSING_FX";
    public static final String RULE_STALE_SOURCE = "STALE_SOURCE";

    private static final BigDecimal DROP_MEDIUM = new BigDecimal("0.30");
    private static final BigDecimal DROP_HIGH = new BigDecimal("0.50");

    private final DailyMetricRepository dailyMetricRepository;
    private final MetricAnomalyRepository anomalyRepository;
    private final TrackingFactsQuery factsQuery;
    private final AnalyticsProperties properties;

    public AnalyticsAnomalyDetectionService(
            DailyMetricRepository dailyMetricRepository,
            MetricAnomalyRepository anomalyRepository,
            TrackingFactsQuery factsQuery,
            AnalyticsProperties properties
    ) {
        this.dailyMetricRepository = dailyMetricRepository;
        this.anomalyRepository = anomalyRepository;
        this.factsQuery = factsQuery;
        this.properties = properties;
    }

    @Transactional
    public int evaluateDay(UUID workspaceId, LocalDate day) {
        Instant now = Instant.now();
        List<DailyMetric> rows = dailyMetricRepository
                .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(workspaceId, day, day);
        int created = 0;
        for (DailyMetric row : rows) {
            created += evaluateRow(workspaceId, day, row, now);
        }
        if (isSourceStale(workspaceId, now)) {
            long lagSeconds = maxSourceLagSeconds(workspaceId, now);
            upsert(workspaceId, RULE_STALE_SOURCE, "cost_amount", day, "",
                    Map.of(), BigDecimal.valueOf(lagSeconds), null, null,
                    AnomalySeverity.MEDIUM, null, now);
            created++;
        }
        return created;
    }

    private int evaluateRow(UUID workspaceId, LocalDate day, DailyMetric row, Instant now) {
        String currency = row.getCurrency();
        String scopeKey = "currency:" + currency;
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("currency", currency);
        int created = 0;

        Map<LocalDate, DailyMetric> history = new TreeMap<>();
        for (DailyMetric candidate : dailyMetricRepository
                .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(
                        workspaceId, day.minusDays(7), day.minusDays(1))) {
            if (currency.equals(candidate.getCurrency())) {
                history.putIfAbsent(candidate.getMetricDate(), candidate);
            }
        }
        if (history.size() >= 3) {
            BigDecimal commissionBaseline = average(history.values().stream()
                    .map(DailyMetric::getCommissionApproved).toList());
            if (commissionBaseline.signum() > 0) {
                BigDecimal value = row.getCommissionApproved();
                BigDecimal drop = commissionBaseline.subtract(value)
                        .divide(commissionBaseline, MetricCalculator.SCALE, RoundingMode.HALF_UP);
                if (drop.compareTo(DROP_HIGH) >= 0) {
                    upsert(workspaceId, RULE_REVENUE_DROP, "commission_approved", day, scopeKey,
                            new LinkedHashMap<>(scope), value, commissionBaseline, drop,
                            AnomalySeverity.HIGH, currency, now);
                    created++;
                } else if (drop.compareTo(DROP_MEDIUM) >= 0) {
                    upsert(workspaceId, RULE_REVENUE_DROP, "commission_approved", day, scopeKey,
                            new LinkedHashMap<>(scope), value, commissionBaseline, drop,
                            AnomalySeverity.MEDIUM, currency, now);
                    created++;
                }
            }
            BigDecimal costBaseline = average(history.values().stream()
                    .map(DailyMetric::getCostAmount).toList());
            BigDecimal cost = row.getCostAmount();
            if (costBaseline.signum() > 0
                    && cost.compareTo(costBaseline.multiply(BigDecimal.valueOf(2))) >= 0) {
                BigDecimal deviation = cost.subtract(costBaseline)
                        .divide(costBaseline, MetricCalculator.SCALE, RoundingMode.HALF_UP);
                AnomalySeverity severity = cost.compareTo(costBaseline.multiply(BigDecimal.valueOf(3))) >= 0
                        ? AnomalySeverity.HIGH : AnomalySeverity.MEDIUM;
                upsert(workspaceId, RULE_SPEND_SPIKE, "cost_amount", day, scopeKey,
                        new LinkedHashMap<>(scope), cost, costBaseline, deviation,
                        severity, currency, now);
                created++;
            }
        }

        if (row.getClicks() > 100 && row.getConversionsApproved() == 0) {
            Map<String, Object> clicksScope = new LinkedHashMap<>(scope);
            clicksScope.put("clicks", row.getClicks());
            AnomalySeverity severity = row.getClicks() >= 500
                    ? AnomalySeverity.HIGH : AnomalySeverity.MEDIUM;
            upsert(workspaceId, RULE_ZERO_CONVERSION, "conversions_approved", day, scopeKey,
                    clicksScope, BigDecimal.ZERO, null, null, severity, currency, now);
            created++;
        }

        if (row.getFlags().contains("FX_MISSING")) {
            upsert(workspaceId, RULE_MISSING_FX, "commission_approved", day, scopeKey,
                    new LinkedHashMap<>(scope), row.getCommissionApproved(), null, null,
                    AnomalySeverity.HIGH, currency, now);
            created++;
        }
        return created;
    }

    private boolean isSourceStale(UUID workspaceId, Instant now) {
        SourceFreshness cost = factsQuery.costFreshness(workspaceId);
        SourceFreshness conversion = factsQuery.conversionFreshness(workspaceId);
        return stale(cost, now, properties.getFreshness().getCostStaleSeconds())
                || stale(conversion, now, properties.getFreshness().getConversionStaleSeconds());
    }

    private long maxSourceLagSeconds(UUID workspaceId, Instant now) {
        return Math.max(
                lagSeconds(factsQuery.costFreshness(workspaceId), now),
                lagSeconds(factsQuery.conversionFreshness(workspaceId), now));
    }

    private static boolean stale(SourceFreshness freshness, Instant now, long staleSeconds) {
        if (freshness == null || freshness.lastSuccessAt() == null) {
            return true;
        }
        return lagSeconds(freshness, now) > staleSeconds;
    }

    private static long lagSeconds(SourceFreshness freshness, Instant now) {
        if (freshness == null || freshness.lastSuccessAt() == null) {
            return 0L;
        }
        return Math.max(0L, Duration.between(freshness.lastSuccessAt(), now).getSeconds());
    }

    private static BigDecimal average(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return BigDecimal.ZERO.setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP);
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal value : values) {
            sum = sum.add(value == null ? BigDecimal.ZERO : value);
        }
        return sum.divide(BigDecimal.valueOf(values.size()), MetricCalculator.SCALE, RoundingMode.HALF_UP);
    }

    private void upsert(
            UUID workspaceId,
            String ruleCode,
            String metricCode,
            LocalDate day,
            String scopeKey,
            Map<String, Object> scope,
            BigDecimal observed,
            BigDecimal baseline,
            BigDecimal deviation,
            AnomalySeverity severity,
            String currency,
            Instant now
    ) {
        Optional<MetricAnomaly> existing = anomalyRepository
                .findFirstByWorkspaceIdAndRuleCodeAndMetricCodeAndMetricDateAndScopeKeyAndStatusIn(
                        workspaceId, ruleCode, metricCode, day, scopeKey,
                        List.of(AnomalyStatus.OPEN, AnomalyStatus.ACKNOWLEDGED));
        if (existing.isPresent()) {
            existing.get().updateObservation(
                    observed, baseline, deviation, severity, currency, scope, now);
            anomalyRepository.save(existing.get());
        } else {
            anomalyRepository.save(MetricAnomaly.create(
                    workspaceId, ruleCode, metricCode, day, scopeKey, scope,
                    observed, baseline, deviation, severity, currency, now));
        }
    }
}
