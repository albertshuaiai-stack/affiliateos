package com.affiliateos.backend.tracking.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Google Ads metrics push limits / completeness configuration (4.6 §7.2, §15.5).
 * max-body-bytes and max-rows are fixed safety bounds; cutoff-hour configures the
 * account-local cutoff (report_date + 1 day + cutoffHour) for COMPLETE/PARTIAL.
 */
@Component
public class MetricsProperties {

    public static final int MAX_BODY_BYTES = 2 * 1024 * 1024;

    private final int maxRows;
    private final int cutoffHour;
    private final int maxFutureDays;

    public MetricsProperties(
            @Value("${affiliateos.tracking.metrics.max-rows:5000}") int maxRows,
            @Value("${affiliateos.tracking.metrics.cutoff-hour:6}") int cutoffHour,
            @Value("${affiliateos.tracking.metrics.max-future-days:1}") int maxFutureDays
    ) {
        this.maxRows = maxRows;
        this.cutoffHour = cutoffHour;
        this.maxFutureDays = maxFutureDays;
    }

    public int maxRows() {
        return maxRows;
    }

    public int cutoffHour() {
        return cutoffHour;
    }

    public int maxFutureDays() {
        return maxFutureDays;
    }
}
