package com.affiliateos.backend.analytics.domain;

/**
 * Refresh source scope. Phase A (4.10.2, 4.6 sources only) executes ALL;
 * COST / CONVERSION / REVENUE scoped refreshes are not enabled yet.
 */
public enum RefreshSourceScope {
    ALL,
    COST,
    CONVERSION,
    REVENUE;

    public boolean supportedInPhaseA() {
        return this == ALL;
    }
}
