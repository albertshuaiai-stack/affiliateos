package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.application.FreshnessSnapshot.SourceState;
import com.affiliateos.backend.analytics.domain.MetricRefreshRun;
import com.affiliateos.backend.analytics.domain.RefreshRunStatus;
import com.affiliateos.backend.analytics.infrastructure.CommissionFactsQuery;
import com.affiliateos.backend.analytics.infrastructure.MetricRefreshRunRepository;
import com.affiliateos.backend.analytics.infrastructure.TrackingFactsQuery;
import com.affiliateos.backend.analytics.infrastructure.TrackingFactsQuery.SourceFreshness;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Data freshness / quality read (4.10 §5.1 GET /analytics/data-freshness).
 * analytics:read only. cost / conversion come from the 4.6 sources (last
 * visible write + max metric date, lag in seconds, stale after the configured
 * threshold); revenue (4.10.3) comes from the 4.7 commission ledger (latest
 * observation recorded_at + max commission metric_date; no observations ->
 * all-null and not stale, like Phase A). overallStale = cost stale or
 * conversion stale or revenue stale. lastRefreshRunId = latest SUCCEEDED run
 * (else the latest run).
 */
@Service
public class AnalyticsFreshnessService {

    private final WorkspaceAuthorizationService authorizationService;
    private final MetricRefreshRunRepository runRepository;
    private final TrackingFactsQuery factsQuery;
    private final CommissionFactsQuery commissionFactsQuery;
    private final AnalyticsProperties properties;

    public AnalyticsFreshnessService(
            WorkspaceAuthorizationService authorizationService,
            MetricRefreshRunRepository runRepository,
            TrackingFactsQuery factsQuery,
            CommissionFactsQuery commissionFactsQuery,
            AnalyticsProperties properties
    ) {
        this.authorizationService = authorizationService;
        this.runRepository = runRepository;
        this.factsQuery = factsQuery;
        this.commissionFactsQuery = commissionFactsQuery;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public FreshnessSnapshot getFreshness(UUID actorUserId, UUID workspaceId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.READ);
        Instant now = Instant.now();
        SourceState cost = toState(
                factsQuery.costFreshness(workspaceId), now,
                properties.getFreshness().getCostStaleSeconds());
        SourceState conversion = toState(
                factsQuery.conversionFreshness(workspaceId), now,
                properties.getFreshness().getConversionStaleSeconds());
        SourceState revenue = revenueState(commissionFactsQuery.freshness(workspaceId), now);

        UUID lastRunId = runRepository
                .findFirstByWorkspaceIdAndStatusOrderByFinishedAtDescIdDesc(workspaceId, RefreshRunStatus.SUCCEEDED)
                .map(MetricRefreshRun::getId)
                .orElseGet(() -> runRepository
                        .findFirstByWorkspaceIdOrderByCreatedAtDescIdDesc(workspaceId)
                        .map(MetricRefreshRun::getId)
                        .orElse(null));
        boolean overallStale = cost.stale() || conversion.stale() || revenue.stale();
        return new FreshnessSnapshot(cost, conversion, revenue, lastRunId, overallStale);
    }

    private SourceState revenueState(SourceFreshness freshness, Instant now) {
        if (freshness == null || freshness.lastSuccessAt() == null) {
            // no 4.7 observations yet: revenue source unknown, not stale (Phase A behaviour)
            return new SourceState(null, null, null, false);
        }
        return toState(freshness, now, properties.getFreshness().getRevenueStaleSeconds());
    }

    private static SourceState toState(SourceFreshness freshness, Instant now, long staleSeconds) {
        if (freshness == null || freshness.lastSuccessAt() == null) {
            return new SourceState(
                    null,
                    freshness == null ? null : freshness.maxMetricDate(),
                    null,
                    true
            );
        }
        long lagSeconds = Math.max(0, Duration.between(freshness.lastSuccessAt(), now).getSeconds());
        return new SourceState(
                freshness.lastSuccessAt(),
                freshness.maxMetricDate(),
                lagSeconds,
                lagSeconds > staleSeconds
        );
    }
}
