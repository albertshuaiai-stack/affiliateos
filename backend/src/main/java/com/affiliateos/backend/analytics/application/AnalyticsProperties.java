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
