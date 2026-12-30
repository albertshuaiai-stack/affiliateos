package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.AnalyticsReportService;
import com.affiliateos.backend.analytics.application.AnalyticsReportViews;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 4.10.4 read-only analytics query endpoints over the materialized metrics:
 * GET /overview, GET /timeseries, GET /performance. All responses are
 * no-store (aggregated financial data). analytics:read only (OWNER/ADMIN).
 * Period filters use metric_date inclusive; default last 30 days, max 366
 * days; every response carries the R3-05 disclosure (contribution margin
 * estimate, NOT net profit). Revenue/anomalies/exports are later 4.10 steps
 * (4.10.3 waits for 4.7; anomalies 4.10.5; exports 4.10.6).
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/analytics")
public class AnalyticsReportController {

    private final AnalyticsReportService reportService;

    public AnalyticsReportController(AnalyticsReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/overview")
    public ResponseEntity<AnalyticsReportViews.Overview> overview(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) LocalDate dateFrom,
            @RequestParam(required = false) LocalDate dateTo,
            @RequestParam(required = false) String currency,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(reportService.overview(
                resolveUserId(jwt), workspaceId, dateFrom, dateTo, currency));
    }

    @GetMapping("/timeseries")
    public ResponseEntity<AnalyticsReportViews.Timeseries> timeseries(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String metric,
            @RequestParam(required = false) String groupBy,
            @RequestParam(required = false) LocalDate dateFrom,
            @RequestParam(required = false) LocalDate dateTo,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) UUID campaignId,
            @RequestParam(required = false) UUID offerId,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) UUID contentAssetId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(reportService.timeseries(
                resolveUserId(jwt), workspaceId, metric, groupBy,
                dateFrom, dateTo, currency, campaignId, offerId, channel, contentAssetId));
    }

    @GetMapping("/performance")
    public ResponseEntity<AnalyticsReportViews.Performance> performance(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String groupBy,
            @RequestParam(required = false) LocalDate dateFrom,
            @RequestParam(required = false) LocalDate dateTo,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String sortBy,
            @RequestParam(defaultValue = "true") boolean desc,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(reportService.performance(
                resolveUserId(jwt), workspaceId, groupBy, dateFrom, dateTo, currency,
                status, sortBy, desc, page, size));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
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
