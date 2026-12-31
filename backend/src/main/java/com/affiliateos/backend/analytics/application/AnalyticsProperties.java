package com.affiliateos.backend.analytics.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Analytics knobs (optional; safe defaults). Freshness thresholds mirror the
 * 4.6 freshness idea: a source without fresh visible writes is stale. Phase A
 * has no scheduler (4.10.7); cost facts are pushed daily and conversions are
 * pushed by the affiliate network, so conversion staleness defaults lower.
 */
@ConfigurationProperties(prefix = "affiliateos.analytics")
public class AnalyticsProperties {

    private Freshness freshness = new Freshness();

    /**
     * FINAL data-state cutoff (词典 v1 / 4.6.4): a metric day can only be
     * FINAL when report_date &lt;= today (UTC, conservative) - this many days.
     */
    private long finalCutoffDays = 92;

    public long getFinalCutoffDays() {
        return finalCutoffDays;
    }

    public void setFinalCutoffDays(long finalCutoffDays) {
        this.finalCutoffDays = finalCutoffDays;
    }

    public Freshness getFreshness() {
        return freshness;
    }

    public void setFreshness(Freshness freshness) {
        this.freshness = freshness == null ? new Freshness() : freshness;
    }

    public static class Freshness {

        private long costStaleSeconds = 86_400;
        private long conversionStaleSeconds = 3_600;

        public long getCostStaleSeconds() {
            return costStaleSeconds;
        }

        public void setCostStaleSeconds(long costStaleSeconds) {
            this.costStaleSeconds = costStaleSeconds;
        }

        public long getConversionStaleSeconds() {
            return conversionStaleSeconds;
        }

        public void setConversionStaleSeconds(long conversionStaleSeconds) {
            this.conversionStaleSeconds = conversionStaleSeconds;
        }
    }
}
