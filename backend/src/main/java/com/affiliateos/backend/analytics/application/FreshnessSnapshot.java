package com.affiliateos.backend.analytics.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Data freshness read (4.10 §5.1 data-freshness / 4.10.2 "数据质量/新鲜度读").
 * cost / conversion reflect the 4.6 sources (last visible write + max metric
 * date); revenue is not available in Phase A (4.10.3 waits for 4.7) and is
 * reported as all-null, not stale. overallStale covers the available sources.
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
