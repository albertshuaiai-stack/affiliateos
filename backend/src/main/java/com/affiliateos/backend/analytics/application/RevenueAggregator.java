package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.application.CommissionFacts.Fact;
import com.affiliateos.backend.analytics.domain.RevenueMetric;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 4.10.3 revenue aggregation from the 4.7 commission_facts read contract:
 * grain workspace x metric_date x commission currency (original currency, no
 * FX conversion, never summed across currencies) x status x offer x network
 * account; commission_amount = SUM(amount), commission_count = COUNT(*);
 * amounts are 6-digit HALF_UP. offer_name / network_label are snapshotted
 * from the current 4.3/4.7 dimension rows at refresh time. flags stay empty
 * in Phase A. Deterministic order; empty facts -> empty list.
 */
public final class RevenueAggregator {

    public static final String FORMULA_VERSION = "v2";

    private RevenueAggregator() {
    }

    public static List<RevenueMetric> aggregate(
            UUID workspaceId,
            LocalDate day,
            List<Fact> facts,
            UUID runId,
            String formulaVersion,
            Instant refreshedAt
    ) {
        record Key(LocalDate date, String currency, String status, UUID offerId, UUID networkAccountId)
                implements Comparable<Key> {
            @Override
            public int compareTo(Key other) {
                int cmp = date.compareTo(other.date);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = currency.compareTo(other.currency);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = status.compareTo(other.status);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = compareNullable(offerId, other.offerId);
                return cmp != 0 ? cmp : compareNullable(networkAccountId, other.networkAccountId);
            }

            private static int compareNullable(UUID left, UUID right) {
                if (left == null && right == null) {
                    return 0;
                }
                if (left == null) {
                    return 1;
                }
                if (right == null) {
                    return -1;
                }
                return left.compareTo(right);
            }
        }

        Map<Key, List<Fact>> groups = new LinkedHashMap<>();
        for (Fact fact : facts) {
            if (fact.metricDate() != null && !fact.metricDate().equals(day)) {
                continue;
            }
            Key key = new Key(day, fact.currency(), fact.status(), fact.offerId(), fact.networkAccountId());
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(fact);
        }
        List<Map.Entry<Key, List<Fact>>> entries = new ArrayList<>(groups.entrySet());
        entries.sort(Map.Entry.comparingByKey());
        List<RevenueMetric> metrics = new ArrayList<>(entries.size());
        for (Map.Entry<Key, List<Fact>> entry : entries) {
            Key key = entry.getKey();
            List<Fact> rows = entry.getValue();
            BigDecimal total = BigDecimal.ZERO;
            String offerName = null;
            String networkLabel = null;
            for (Fact fact : rows) {
                if (fact.amount() != null) {
                    total = total.add(fact.amount());
                }
                if (offerName == null) {
                    offerName = fact.offerName();
                }
                if (networkLabel == null) {
                    networkLabel = fact.networkLabel();
                }
            }
            metrics.add(RevenueMetric.create(
                    workspaceId, key.date(), key.currency(), key.status(),
                    key.offerId(), key.networkAccountId(),
                    total.setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP),
                    rows.size(), offerName, networkLabel, List.of(),
                    formulaVersion == null ? FORMULA_VERSION : formulaVersion, runId, refreshedAt));
        }
        return metrics;
    }
}
