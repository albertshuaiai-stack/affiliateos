package com.affiliateos.backend.analytics.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 4.10.7 background refresh scheduler knobs (Phase A built-in Spring
 * scheduler, single instance; design Q16). The scheduler refreshes the
 * incremental window [today(UTC) - windowDays, today(UTC) - 1] for every ACTIVE
 * workspace; the 4.9 task handler {@code analytics.metric_refresh} uses the
 * same window logic when triggered through the automation worker.
 */
@ConfigurationProperties(prefix = "affiliateos.analytics.refresh")
public class AnalyticsRefreshScheduleProperties {

    /** Enables the built-in background refresh scheduler (default true; tests set false). */
    private boolean enabled = true;

    /** Delay between scheduler ticks in milliseconds (default 15 min). */
    private long intervalMs = 900_000L;

    /** Initial delay before the first tick in milliseconds (default 60 s). */
    private long initialDelayMs = 60_000L;

    /** Incremental window length in days, ending yesterday (UTC) (default 2). */
    private int windowDays = 2;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getIntervalMs() {
        return intervalMs;
    }

    public void setIntervalMs(long intervalMs) {
        this.intervalMs = intervalMs;
    }

    public long getInitialDelayMs() {
        return initialDelayMs;
    }

    public void setInitialDelayMs(long initialDelayMs) {
        this.initialDelayMs = initialDelayMs;
    }

    public int getWindowDays() {
        return windowDays;
    }

    public void setWindowDays(int windowDays) {
        this.windowDays = windowDays;
    }
}
