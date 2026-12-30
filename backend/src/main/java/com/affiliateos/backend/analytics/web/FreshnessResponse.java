package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.FreshnessSnapshot;
import com.affiliateos.backend.analytics.application.FreshnessSnapshot.SourceState;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record FreshnessResponse(
        SourceResponse cost,
        SourceResponse conversion,
        SourceResponse revenue,
        UUID lastRefreshRunId,
        boolean overallStale
) {

    public record SourceResponse(
            Instant lastSuccessAt,
            LocalDate maxMetricDate,
            Long lagSeconds,
            boolean stale
    ) {

        public static SourceResponse from(SourceState state) {
            return new SourceResponse(
                    state.lastSuccessAt(), state.maxMetricDate(), state.lagSeconds(), state.stale());
        }
    }

    public static FreshnessResponse from(FreshnessSnapshot snapshot) {
        return new FreshnessResponse(
                SourceResponse.from(snapshot.cost()),
                SourceResponse.from(snapshot.conversion()),
                SourceResponse.from(snapshot.revenue()),
                snapshot.lastRefreshRunId(),
                snapshot.overallStale());
    }
}
