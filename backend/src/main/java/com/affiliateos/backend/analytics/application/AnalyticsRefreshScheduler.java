package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.application.AnalyticsScheduledRefreshService.Outcome;
import com.affiliateos.backend.analytics.application.AnalyticsScheduledRefreshService.Window;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * 4.10.7 built-in background refresh scheduler (Phase A, design Q16: single
 * instance Spring scheduler; the 4.9 task handler analytics.metric_refresh is
 * the durable/4.9-linked path once scheduled jobs are materialized). Every
 * tick (default 15 min, initial delay 60 s; affiliateos.analytics.refresh.*)
 * iterates ACTIVE workspaces and refreshes the incremental window
 * [today(UTC) - windowDays, today(UTC) - 1] through
 * AnalyticsScheduledRefreshService: a workspace with an active run is skipped
 * (ACTIVE_RUN), failures are logged per workspace and never stop the tick.
 * Disable with affiliateos.analytics.refresh.enabled=false (tests).
 * Manual POST /analytics/refresh stays synchronous 200 in Phase A.
 */
@Component
public class AnalyticsRefreshScheduler {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsRefreshScheduler.class);

    private final AnalyticsRefreshScheduleProperties properties;
    private final AnalyticsScheduledRefreshService refreshService;
    private final WorkspaceLookup workspaceLookup;

    public AnalyticsRefreshScheduler(
            AnalyticsRefreshScheduleProperties properties,
            AnalyticsScheduledRefreshService refreshService,
            WorkspaceLookup workspaceLookup
    ) {
        this.properties = properties;
        this.refreshService = refreshService;
        this.workspaceLookup = workspaceLookup;
    }

    @Scheduled(
            fixedDelayString = "${affiliateos.analytics.refresh.interval-ms:900000}",
            initialDelayString = "${affiliateos.analytics.refresh.initial-delay-ms:60000}"
    )
    public void scheduledTick() {
        if (!properties.isEnabled()) {
            return;
        }
        try {
            int refreshed = runScheduledRefresh();
            if (refreshed > 0) {
                log.info("Analytics refresh scheduler: refreshedWorkspaces={}", refreshed);
            }
        } catch (RuntimeException exception) {
            log.warn("Analytics refresh scheduler tick failed: {}", exception.getClass().getSimpleName());
        }
    }

    /** One scheduler pass; returns the number of workspaces actually refreshed. */
    public int runScheduledRefresh() {
        int windowDays = Math.max(1, Math.min(properties.getWindowDays(),
                AnalyticsScheduledRefreshService.MAX_WINDOW_DAYS));
        Window window = refreshService.incrementalWindow(windowDays);
        List<UUID> workspaceIds = workspaceLookup.listActiveWorkspaceIds();
        int refreshed = 0;
        for (UUID workspaceId : workspaceIds) {
            try {
                Outcome outcome = refreshService.refresh(workspaceId, window.from(), window.to(), null);
                if (!outcome.skipped()) {
                    refreshed++;
                }
            } catch (RuntimeException exception) {
                log.warn("Analytics refresh scheduler: workspace {} failed: {}",
                        workspaceId, exception.getClass().getSimpleName());
            }
        }
        return refreshed;
    }
}
