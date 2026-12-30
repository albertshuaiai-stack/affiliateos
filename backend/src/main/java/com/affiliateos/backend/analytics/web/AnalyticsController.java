package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.AnalyticsFreshnessService;
import com.affiliateos.backend.analytics.application.MetricRefreshExecutor;
import com.affiliateos.backend.analytics.application.MetricRefreshRunQueryService;
import com.affiliateos.backend.analytics.application.MetricRefreshService;
import com.affiliateos.backend.analytics.application.RefreshRunView;
import com.affiliateos.backend.analytics.application.ReportingSettingsService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * 4.10 analytics endpoints delivered by 4.10.2 (first 4.6-source slice):
 * refresh trigger + refresh runs + data freshness + reporting settings.
 * Every response is no-store (aggregated financial data). Reads require
 * analytics:read, writes analytics:manage (OWNER/ADMIN only). Query endpoints
 * (overview/timeseries/performance) and exports/anomalies land in later 4.10
 * steps (4.10.4+).
 *
 * <p>Review P1-2 / design deviation (phase A): POST /refresh executes the
 * refresh synchronously inside the request and therefore returns 200 OK with
 * the final status (not 202 Accepted). The refresh-run state machine,
 * single-active-run constraint and per-day transactions are already shaped
 * for an asynchronous worker; the scheduler/worker switch (4.10.7) will change
 * the endpoint back to 202 + polling without changing the DB model.</p>
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/analytics")
public class AnalyticsController {

    private final MetricRefreshService refreshService;
    private final MetricRefreshExecutor refreshExecutor;
    private final MetricRefreshRunQueryService runQueryService;
    private final AnalyticsFreshnessService freshnessService;
    private final ReportingSettingsService settingsService;

    public AnalyticsController(
            MetricRefreshService refreshService,
            MetricRefreshExecutor refreshExecutor,
            MetricRefreshRunQueryService runQueryService,
            AnalyticsFreshnessService freshnessService,
            ReportingSettingsService settingsService
    ) {
        this.refreshService = refreshService;
        this.refreshExecutor = refreshExecutor;
        this.runQueryService = runQueryService;
        this.freshnessService = freshnessService;
        this.settingsService = settingsService;
    }

    /**
     * Requests a refresh and executes it synchronously in Phase A (no
     * scheduler yet, 4.10.7) - 200 OK with the final status. A repeated
     * Idempotency-Key returns the existing run without creating a second one.
     * 409 when another run is QUEUED/RUNNING.
     */
    @PostMapping("/refresh")
    public ResponseEntity<RefreshQueuedResponse> refresh(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) RefreshRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        RefreshRunView requested = refreshService.requestRefresh(
                actorUserId,
                workspaceId,
                request == null ? null : request.windowFrom(),
                request == null ? null : request.windowTo(),
                request == null ? null : request.sourceScope(),
                idempotencyKey
        );
        RefreshRunView effective = requested;
        if ("QUEUED".equals(requested.status())) {
            effective = refreshExecutor.execute(workspaceId, requested.id());
        }
        return noStore(HttpStatus.OK,
                new RefreshQueuedResponse(effective.id(), effective.status()));
    }

    @GetMapping("/refresh-runs")
    public ResponseEntity<RefreshRunPageResponse> listRefreshRuns(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        Page<RefreshRunView> runs = runQueryService.listRuns(
                actorUserId, workspaceId, status, page, size);
        return noStore(HttpStatus.OK, RefreshRunPageResponse.from(runs));
    }

    @GetMapping("/refresh-runs/{runId}")
    public ResponseEntity<RefreshRunResponse> getRefreshRun(
            @PathVariable UUID workspaceId,
            @PathVariable UUID runId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        RefreshRunView view = runQueryService.getRun(resolveUserId(jwt), workspaceId, runId);
        return noStore(HttpStatus.OK, RefreshRunResponse.from(view));
    }

    @GetMapping("/data-freshness")
    public ResponseEntity<FreshnessResponse> getDataFreshness(
            @PathVariable UUID workspaceId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, FreshnessResponse.from(
                freshnessService.getFreshness(resolveUserId(jwt), workspaceId)));
    }

    @GetMapping("/settings")
    public ResponseEntity<ReportingSettingsResponse> getSettings(
            @PathVariable UUID workspaceId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, ReportingSettingsResponse.from(
                settingsService.getSettings(resolveUserId(jwt), workspaceId)));
    }

    @PutMapping("/settings")
    public ResponseEntity<ReportingSettingsResponse> updateSettings(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) UpdateReportingSettingsRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, ReportingSettingsResponse.from(
                settingsService.updateSettings(
                        resolveUserId(jwt), workspaceId,
                        request == null ? null : request.displayTimezone(),
                        request == null ? null : request.weekStart())));
    }

    private static <T> ResponseEntity<T> noStore(HttpStatus status, T body) {
        return ResponseEntity.status(status)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(body);
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
