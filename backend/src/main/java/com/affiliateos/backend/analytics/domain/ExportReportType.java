package com.affiliateos.backend.analytics.domain;

/**
 * Export report types (4.10 §3.3.6 / §5.1). Phase A (4.10.6) implements
 * OVERVIEW_TREND (daily_metrics rows) and CAMPAIGN_PERFORMANCE
 * (campaign_metrics rows); REVENUE waits for 4.10.3 (4.7 commission facts) and
 * ANOMALIES for 4.10.5 - both are reserved in the DB CHECK but rejected by the
 * API with 400 VALIDATION_FAILED until then.
 */
public enum ExportReportType {
    OVERVIEW_TREND,
    CAMPAIGN_PERFORMANCE,
    REVENUE,
    ANOMALIES;

    public boolean supportedInPhaseA() {
        return this == OVERVIEW_TREND || this == CAMPAIGN_PERFORMANCE;
    }
}
