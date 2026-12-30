package com.affiliateos.backend.usage.application;

import java.time.Instant;
import java.util.List;

public record UsageReport(
        Period period,
        List<UsageTotal> totals,
        List<UsageSeriesPoint> series
) {

    public record Period(
            Instant from,
            Instant to
    ) {
    }
}
