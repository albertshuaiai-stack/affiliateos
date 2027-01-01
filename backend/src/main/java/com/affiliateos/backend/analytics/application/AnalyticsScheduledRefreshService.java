package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.AnalyticsFormulaVersion;
import com.affiliateos.backend.analytics.domain.MetricRefreshRun;
import com.affiliateos.backend.analytics.domain.RefreshRunStatus;
import com.affiliateos.backend.analytics.domain.RefreshSourceScope;
import com.affiliateos.backend.analytics.domain.RefreshTriggerType;
import com.affiliateos.backend.analytics.infrastructure.MetricRefreshRunRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Shared background refresh core (4.10.7): creates a SCHEDULED_INCREMENTAL
 * refresh run (requested_by = null, no audit - the run table is the record,
 * design §6; triggerType SCHEDULED_INCREMENTAL) for an active workspace and
 * executes it through {@link MetricRefreshExecutor} (claim -> per-day
 * recompute -> SUCCEEDED/PARTIAL/FAILED).
 *
 * <p>Concurrency / idempotency: one active (QUEUED/RUNNING) run per workspace
 * is guaranteed by the metric_refresh_runs partial unique index; when any
 * active run exists the trigger is skipped (reason ACTIVE_RUN); a unique
 * violation from a race is also mapped to ACTIVE_RUN. An optional
 * idempotencyKey (the 4.9 task handler passes "task:{taskRunId}") makes task
 * retries return the existing run (reason IDEMPOTENT) instead of creating a
 * new snapshot.</p>
 *
 * <p>Intentionally NOT @Transactional: the run row must be committed before
 * MetricRefreshExecutor claims it in its own REQUIRES_NEW transaction.</p>
 */
@Service
public class AnalyticsScheduledRefreshService {

    public static final int DEFAULT_WINDOW_DAYS = 2;
    public static final int MAX_TASK_WINDOW_DAYS = 31;
    public static final int MAX_WINDOW_DAYS = 366;

    public record Outcome(RefreshRunView run, boolean skipped, String reason) {
    }

    private final WorkspaceLookup workspaceLookup;
    private final MetricRefreshRunRepository runRepository;
    private final MetricRefreshExecutor executor;
    private final Clock clock;

    public AnalyticsScheduledRefreshService(
            WorkspaceLookup workspaceLookup,
            MetricRefreshRunRepository runRepository,
            MetricRefreshExecutor executor,
            Clock clock
    ) {
        this.workspaceLookup = workspaceLookup;
        this.runRepository = runRepository;
        this.executor = executor;
        this.clock = clock;
    }

    /** Incremental window: [today(UTC) - windowDays, today(UTC) - 1]. */
    public record Window(LocalDate from, LocalDate to) {
    }

    public Window incrementalWindow(int windowDays) {
        LocalDate to = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(1);
        return new Window(to.minusDays(windowDays - 1L), to);
    }

    public Outcome refresh(UUID workspaceId, LocalDate windowFrom, LocalDate windowTo, String idempotencyKey) {
        if (windowFrom == null || windowTo == null || windowFrom.isAfter(windowTo)) {
            throw new IllegalArgumentException("windowFrom and windowTo are required and must be ordered");
        }
        if (!workspaceLookup.isActive(workspaceId)) {
            return new Outcome(null, true, "WORKSPACE_INACTIVE");
        }
        if (idempotencyKey != null) {
            Optional<MetricRefreshRun> existing =
                    runRepository.findFirstByWorkspaceIdAndIdempotencyKey(workspaceId, idempotencyKey);
            if (existing.isPresent()) {
                return new Outcome(RefreshRunView.from(existing.get()), true, "IDEMPOTENT");
            }
        }
        if (runRepository.existsByWorkspaceIdAndStatusIn(
                workspaceId, List.of(RefreshRunStatus.QUEUED, RefreshRunStatus.RUNNING))) {
            return new Outcome(null, true, "ACTIVE_RUN");
        }
        Instant now = clock.instant();
        MetricRefreshRun run = MetricRefreshRun.queued(
                workspaceId, RefreshTriggerType.SCHEDULED_INCREMENTAL, RefreshSourceScope.ALL,
                windowFrom, windowTo, AnalyticsFormulaVersion.CURRENT, null, idempotencyKey, now);
        try {
            run = runRepository.saveAndFlush(run);
        } catch (DataIntegrityViolationException exception) {
            return new Outcome(null, true, "ACTIVE_RUN");
        }
        RefreshRunView view = executor.execute(workspaceId, run.getId());
        return new Outcome(view, false, null);
    }
}
