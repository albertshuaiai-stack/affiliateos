package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.MetricRefreshRun;
import com.affiliateos.backend.analytics.domain.RefreshRunStatus;
import com.affiliateos.backend.analytics.infrastructure.MetricRefreshRunRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Short independent transactions for the refresh run lifecycle (claim /
 * finish / fail) so that per-day work can be committed independently and a
 * failed day leaves earlier days intact (4.10 §2.2 window recompute, PARTIAL).
 */
@Service
public class MetricRefreshRunStateService {

    private final MetricRefreshRunRepository runRepository;

    public MetricRefreshRunStateService(MetricRefreshRunRepository runRepository) {
        this.runRepository = runRepository;
    }

    public record ClaimResult(MetricRefreshRun run, boolean claimed) {
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ClaimResult claim(UUID workspaceId, UUID runId) {
        MetricRefreshRun run = runRepository.findByIdAndWorkspaceId(runId, workspaceId)
                .orElseThrow(AnalyticsRefreshRunNotFoundException::new);
        if (run.getStatus() == RefreshRunStatus.QUEUED) {
            run.markRunning(Instant.now());
            return new ClaimResult(runRepository.saveAndFlush(run), true);
        }
        if (run.getStatus() == RefreshRunStatus.RUNNING) {
            return new ClaimResult(run, false);
        }
        return new ClaimResult(run, false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public MetricRefreshRun finish(
            UUID workspaceId,
            UUID runId,
            int daysTotal,
            int daysSucceeded,
            int daysFailed,
            long rowsWritten,
            String errorSummary
    ) {
        MetricRefreshRun run = runRepository.findByIdAndWorkspaceId(runId, workspaceId)
                .orElseThrow(AnalyticsRefreshRunNotFoundException::new);
        if (run.getStatus() == RefreshRunStatus.RUNNING) {
            run.complete(daysTotal, daysSucceeded, daysFailed, rowsWritten, errorSummary, Instant.now());
            return runRepository.saveAndFlush(run);
        }
        return run;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public MetricRefreshRun fail(UUID workspaceId, UUID runId, String summary) {
        MetricRefreshRun run = runRepository.findByIdAndWorkspaceId(runId, workspaceId)
                .orElseThrow(AnalyticsRefreshRunNotFoundException::new);
        if (run.getStatus() == RefreshRunStatus.QUEUED || run.getStatus() == RefreshRunStatus.RUNNING) {
            run.fail(summary, Instant.now());
            return runRepository.saveAndFlush(run);
        }
        return run;
    }
}
