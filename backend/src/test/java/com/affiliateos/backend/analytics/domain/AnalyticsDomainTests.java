package com.affiliateos.backend.analytics.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalyticsDomainTests {

    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");
    private static final LocalDate DAY = LocalDate.parse("2026-12-29");

    @Test
    void shouldFollowRefreshRunStateMachine() {
        assertEquals(Set.of(RefreshRunStatus.RUNNING, RefreshRunStatus.FAILED),
                RefreshRunStatus.QUEUED.allowedNext());
        assertEquals(EnumSet.of(RefreshRunStatus.SUCCEEDED, RefreshRunStatus.PARTIAL, RefreshRunStatus.FAILED),
                RefreshRunStatus.RUNNING.allowedNext());
        assertTrue(RefreshRunStatus.SUCCEEDED.allowedNext().isEmpty());
        assertTrue(RefreshRunStatus.PARTIAL.allowedNext().isEmpty());
        assertTrue(RefreshRunStatus.FAILED.allowedNext().isEmpty());

        MetricRefreshRun succeeded = run();
        succeeded.markRunning(NOW.plusSeconds(1));
        succeeded.complete(2, 2, 0, 5, null, NOW.plusSeconds(5));
        assertEquals(RefreshRunStatus.SUCCEEDED, succeeded.getStatus());
        assertEquals(2, succeeded.getDaysTotal());
        assertEquals(5, succeeded.getRowsWritten());
        assertThrows(IllegalStateException.class,
                () -> succeeded.complete(2, 2, 0, 5, null, NOW.plusSeconds(6)));
        assertThrows(IllegalStateException.class, () -> succeeded.markRunning(NOW.plusSeconds(7)));

        MetricRefreshRun partial = run();
        partial.markRunning(NOW);
        partial.complete(3, 2, 1, 4, "2026-12-29: SQLException", NOW.plusSeconds(9));
        assertEquals(RefreshRunStatus.PARTIAL, partial.getStatus());
        assertEquals("2026-12-29: SQLException", partial.getErrorSummary());

        MetricRefreshRun failed = run();
        failed.markRunning(NOW);
        failed.complete(2, 0, 2, 0, "boom", NOW.plusSeconds(9));
        assertEquals(RefreshRunStatus.FAILED, failed.getStatus());
    }

    @Test
    void shouldRejectInvalidRefreshRunTransitionsAndInputs() {
        MetricRefreshRun queued = run();
        assertThrows(IllegalStateException.class,
                () -> queued.complete(1, 1, 0, 1, null, NOW)); // not RUNNING yet
        MetricRefreshRun failing = run();
        failing.fail("queue failed", NOW.plusSeconds(1));
        assertEquals(RefreshRunStatus.FAILED, failing.getStatus());
        assertThrows(IllegalStateException.class, () -> failing.fail("again", NOW.plusSeconds(2)));

        assertThrows(IllegalArgumentException.class, () -> MetricRefreshRun.queued(
                UUID.randomUUID(), RefreshTriggerType.MANUAL, RefreshSourceScope.ALL,
                DAY.plusDays(1), DAY, AnalyticsFormulaVersion.CURRENT, null, null, NOW));
        assertThrows(IllegalArgumentException.class, () -> MetricRefreshRun.queued(
                UUID.randomUUID(), RefreshTriggerType.MANUAL, RefreshSourceScope.ALL,
                DAY, DAY, AnalyticsFormulaVersion.CURRENT, null, " ", NOW));
        assertThrows(IllegalArgumentException.class, () -> MetricRefreshRun.queued(
                UUID.randomUUID(), RefreshTriggerType.MANUAL, RefreshSourceScope.ALL,
                DAY, DAY, AnalyticsFormulaVersion.CURRENT, null, "k".repeat(129), NOW));
    }

    @Test
    void shouldValidateReportingSettings() {
        ReportingSettings settings = ReportingSettings.defaults(UUID.randomUUID(), null, NOW);
        assertEquals("UTC", settings.getDisplayTimezone());
        assertEquals(1, settings.getWeekStart());
        settings.update("Asia/Shanghai", 7, UUID.randomUUID(), NOW.plusSeconds(5));
        assertEquals("Asia/Shanghai", settings.getDisplayTimezone());
        assertEquals(7, settings.getWeekStart());

        assertThrows(IllegalArgumentException.class, () -> ReportingSettings.validateTimezone("Not/AZone"));
        assertThrows(IllegalArgumentException.class, () -> ReportingSettings.validateTimezone(" "));
        assertThrows(IllegalArgumentException.class, () -> ReportingSettings.validateTimezone("x".repeat(65)));
        assertThrows(IllegalArgumentException.class, () -> ReportingSettings.validateWeekStart(0));
        assertThrows(IllegalArgumentException.class, () -> ReportingSettings.validateWeekStart(8));
        assertThrows(IllegalArgumentException.class, () -> settings.update("Bad/Zone", null, null, NOW));
    }

    @Test
    void shouldRejectNegativeValuesWhenCreatingMetrics() {
        assertThrows(IllegalArgumentException.class, () -> DailyMetric.create(
                UUID.randomUUID(), DAY, "CNY", -1, 0, java.math.BigDecimal.ZERO,
                0, 0, 0, 0, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO,
                java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, 0, java.math.BigDecimal.ZERO,
                null, java.util.List.of(), AnalyticsFormulaVersion.CURRENT, null, NOW));
    }

    private static MetricRefreshRun run() {
        return MetricRefreshRun.queued(
                UUID.randomUUID(), RefreshTriggerType.MANUAL, RefreshSourceScope.ALL,
                DAY, DAY, AnalyticsFormulaVersion.CURRENT, UUID.randomUUID(), null, NOW);
    }
}
