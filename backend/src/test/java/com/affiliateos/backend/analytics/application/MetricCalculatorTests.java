package com.affiliateos.backend.analytics.application;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MetricCalculatorTests {

    @Test
    void shouldComputeFormulaV2SampleFromMetricDictionary() {
        MetricCalculator.Kpis kpis = MetricCalculator.compute(
                5000, 230, new BigDecimal("160.00"), 1, new BigDecimal("68.16"));

        assertEquals(new BigDecimal("0.046000"), kpis.ctr());
        assertEquals(new BigDecimal("0.004348"), kpis.cvr());
        assertEquals(new BigDecimal("160.000000"), kpis.cpa());
        assertEquals(new BigDecimal("0.296348"), kpis.epc());
        assertEquals(new BigDecimal("0.426000"), kpis.roas());
        assertEquals(new BigDecimal("-0.574000"), kpis.roi());
        assertEquals(new BigDecimal("-91.840000"), kpis.contributionMargin());
    }

    @Test
    void shouldReturnNullForZeroOrMissingDenominators() {
        MetricCalculator.Kpis zeroClicks = MetricCalculator.compute(
                1000, 0, new BigDecimal("10"), 0, BigDecimal.ZERO);
        assertNull(zeroClicks.cvr());
        assertNull(zeroClicks.epc());
        assertEquals(new BigDecimal("0.000000"), zeroClicks.ctr());
        assertNull(zeroClicks.cpa());

        MetricCalculator.Kpis zeroImpressions = MetricCalculator.compute(
                0, 5, new BigDecimal("10"), 0, BigDecimal.ZERO);
        assertNull(zeroImpressions.ctr());
        assertEquals(new BigDecimal("0.000000"), zeroImpressions.cvr());

        MetricCalculator.Kpis zeroCost = MetricCalculator.compute(
                1000, 10, BigDecimal.ZERO, 1, new BigDecimal("5.000000"));
        assertNull(zeroCost.cpa());
        assertNull(zeroCost.roas());
        assertNull(zeroCost.roi());
        assertEquals(new BigDecimal("5.000000"), zeroCost.contributionMargin());
    }

    @Test
    void shouldNotHeadlineWithoutApprovedConversions() {
        // approved = 0, cost = 160, normalized = 0: ROAS 0, CPA null, CVR 0, EPC 0, ROI -1.
        MetricCalculator.Kpis kpis = MetricCalculator.compute(
                5000, 230, new BigDecimal("160.00"), 0, BigDecimal.ZERO);
        assertEquals(new BigDecimal("0.000000"), kpis.cvr());
        assertNull(kpis.cpa());
        assertEquals(new BigDecimal("0.000000"), kpis.epc());
        assertEquals(new BigDecimal("0.000000"), kpis.roas());
        assertEquals(new BigDecimal("-1.000000"), kpis.roi());
        assertEquals(new BigDecimal("-160.000000"), kpis.contributionMargin());
    }

    @Test
    void shouldYieldNullRatiosWhenNormalizedCommissionIsMissing() {
        MetricCalculator.Kpis kpis = MetricCalculator.compute(
                5000, 230, new BigDecimal("160.00"), 1, null);
        assertNull(kpis.epc());
        assertNull(kpis.roas());
        assertNull(kpis.roi());
        assertNull(kpis.contributionMargin());
        assertEquals(new BigDecimal("0.004348"), kpis.cvr());
        assertEquals(new BigDecimal("160.000000"), kpis.cpa());
    }

    @Test
    void shouldRoundHalfUpToSixDecimals() {
        MetricCalculator.Kpis thirds = MetricCalculator.compute(
                3, 2, new BigDecimal("100"), 2, new BigDecimal("1"));
        assertEquals(new BigDecimal("0.666667"), thirds.ctr());
        assertEquals(new BigDecimal("1.000000"), thirds.cvr());
        assertEquals(new BigDecimal("50.000000"), thirds.cpa());
        assertEquals(new BigDecimal("0.500000"), thirds.epc());
        assertEquals(new BigDecimal("0.010000"), thirds.roas());
        assertEquals(new BigDecimal("-0.990000"), thirds.roi());
    }
}
