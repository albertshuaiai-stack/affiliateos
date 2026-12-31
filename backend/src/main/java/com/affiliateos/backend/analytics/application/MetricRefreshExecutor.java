package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.MetricRefreshRun;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Executes a queued refresh run: claim (QUEUED -> RUNNING in its own tx),
 * recompute each day of [windowFrom, windowTo] in its own transaction, then
 * finalize: SUCCEEDED when every day succeeded, PARTIAL when some days
 * failed, FAILED when every day failed (4.10 §2.4). Failures never delete
 * previously materialized values of other days; the failed day is recomputed
 * by a later refresh (new run). Single active run per workspace is guaranteed
 * by the partial unique index + the claim transition.
 *
 * <p>Phase A note: this executor is invoked synchronously by
 * POST /analytics/refresh (and by tests). The scheduled incremental/nightly
 * trigger lands in 4.10.7 (design Q16); no background scheduler runs yet.</p>
 */
@Service
public class MetricRefreshExecutor {

    private static final int MAX_SUMMARY_LENGTH = 480;

    private final MetricRefreshRunStateService stateService;
    private final MetricRefreshDayWriter dayWriter;
    private final AnalyticsAnomalyDetectionService anomalyDetectionService;

    public MetricRefreshExecutor(
            MetricRefreshRunStateService stateService,
            MetricRefreshDayWriter dayWriter,
            AnalyticsAnomalyDetectionService anomalyDetectionService
    ) {
        this.stateService = stateService;
        this.dayWriter = dayWriter;
        this.anomalyDetectionService = anomalyDetectionService;
    }

    public RefreshRunView execute(UUID workspaceId, UUID runId) {
        MetricRefreshRunStateService.ClaimResult claim = stateService.claim(workspaceId, runId);
        MetricRefreshRun run = claim.run();
        if (!claim.claimed()) {
            return RefreshRunView.from(run);
        }

        int succeeded = 0;
        int failed = 0;
        long rowsWritten = 0;
        StringBuilder errors = new StringBuilder();
        try {
            for (LocalDate day = run.getWindowFrom();
                 !day.isAfter(run.getWindowTo());
                 day = day.plusDays(1)) {
                try {
                    rowsWritten += dayWriter.writeDay(workspaceId, day, runId, run.getFormulaVersion());
                    succeeded++;
                    try {
                        anomalyDetectionService.evaluateDay(workspaceId, day);
                    } catch (RuntimeException ignored) {
                        // 4.10.5: anomaly evaluation must never fail the metric refresh
                    }
                } catch (RuntimeException exception) {
                    failed++;
                    if (errors.length() < MAX_SUMMARY_LENGTH / 2) {
                        if (errors.length() > 0) {
                            errors.append("; ");
                        }
                        errors.append(day).append(": ").append(exception.getClass().getSimpleName());
                    }
                }
            }
            int total = succeeded + failed;
            MetricRefreshRun finished = stateService.finish(
                    workspaceId, runId, total, succeeded, failed, rowsWritten,
                    errors.length() == 0 ? null : errors.toString());
            return RefreshRunView.from(finished);
        } catch (RuntimeException exception) {
            stateService.fail(workspaceId, runId,
                    "Refresh execution failed: " + exception.getClass().getSimpleName());
            throw exception;
        }
    }
}
