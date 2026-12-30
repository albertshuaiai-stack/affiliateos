package com.affiliateos.backend.analytics.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Data freshness read (4.10 §5.1 data-freshness / 4.10.2 "数据质量/新鲜度读").
 * cost / conversion reflect the 4.6 sources (last visible write + max metric
 * date). revenue is NOT ENABLED in Phase A (revenue_metrics lands with 4.10.3,
 * which waits for 4.7): its source state is all-null with stale=false ("not
 * enabled", NOT "fresh") - the query layer should treat a null lastSuccessAt
 * as unavailable, not as fresh. overallStale covers the available sources.
 */
public record FreshnessSnapshot(
        SourceState cost,
        SourceState conversion,
        SourceState revenue,
        UUID lastRefreshRunId,
        boolean overallStale
) {

    public record SourceState(
            Instant lastSuccessAt,
            LocalDate maxMetricDate,
            Long lagSeconds,
            boolean stale
    ) {
    }
}
