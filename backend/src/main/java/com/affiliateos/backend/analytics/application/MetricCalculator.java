package com.affiliateos.backend.analytics.application;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * KPI library, formula version v2 (4.10 §4 / 指标词典 v1). All ratios are
 * 6-digit HALF_UP; zero (or missing) denominator yields NULL, never 0 or an
 * estimate. headline conversions = APPROVED only. normalized = approved
 * commission converted into the cost currency (NULL when FX is missing or
 * multiple commission currencies are mixed).
 *
 * <p>R3-05 derived indicator: contribution margin (estimate) = normalized -
 * cost. It is NOT net profit (no other costs); the name Realized Profit /
 * net profit must never appear in Phase A responses or exports.</p>
 */
public final class MetricCalculator {

    public static final int SCALE = 6;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    private MetricCalculator() {
    }

    public record Kpis(
            BigDecimal ctr,
            BigDecimal cvr,
            BigDecimal cpa,
            BigDecimal epc,
            BigDecimal roas,
            BigDecimal roi,
            BigDecimal contributionMargin
    ) {
    }

    public static Kpis compute(
            long impressions,
            long clicks,
            BigDecimal costAmount,
            int conversionsApproved,
            BigDecimal normalizedCommission
    ) {
        BigDecimal cost = costAmount == null ? null : costAmount.setScale(SCALE, ROUNDING);
        BigDecimal normalized = normalizedCommission == null
                ? null : normalizedCommission.setScale(SCALE, ROUNDING);

        BigDecimal ctr = impressions > 0
                ? BigDecimal.valueOf(clicks).divide(BigDecimal.valueOf(impressions), SCALE, ROUNDING)
                : null;
        BigDecimal cvr = clicks > 0
                ? BigDecimal.valueOf(conversionsApproved).divide(BigDecimal.valueOf(clicks), SCALE, ROUNDING)
                : null;
        BigDecimal cpa = conversionsApproved > 0 && cost != null && cost.signum() > 0
                ? cost.divide(BigDecimal.valueOf(conversionsApproved), SCALE, ROUNDING)
                : null;
        BigDecimal epc = clicks > 0 && normalized != null
                ? normalized.divide(BigDecimal.valueOf(clicks), SCALE, ROUNDING)
                : null;
        BigDecimal roas = normalized != null && cost != null && cost.signum() > 0
                ? normalized.divide(cost, SCALE, ROUNDING)
                : null;
        BigDecimal roi = normalized != null && cost != null && cost.signum() > 0
                ? normalized.subtract(cost).divide(cost, SCALE, ROUNDING)
                : null;
        BigDecimal contributionMargin = normalized == null || cost == null
                ? null : normalized.subtract(cost).setScale(SCALE, ROUNDING);
        return new Kpis(ctr, cvr, cpa, epc, roas, roi, contributionMargin);
    }
}
