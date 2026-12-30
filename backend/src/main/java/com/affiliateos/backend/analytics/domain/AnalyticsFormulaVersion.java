package com.affiliateos.backend.analytics.domain;

/**
 * Analytics formula version (4.10 §4 / 指标词典 v1). v2 = CVR approved/clicks,
 * CPA cost/approved, EPC normalized/clicks, ROAS normalized/cost - all 6-digit
 * HALF_UP, zero denominator -> NULL; plus the R3-05 derived indicator
 * contribution margin (estimate) = normalized - cost.
 */
public final class AnalyticsFormulaVersion {

    public static final String CURRENT = "v2";

    private AnalyticsFormulaVersion() {
    }
}
