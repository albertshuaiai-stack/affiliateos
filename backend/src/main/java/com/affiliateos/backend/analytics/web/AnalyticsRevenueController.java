package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.AnalyticsRevenueService;
import com.affiliateos.backend.analytics.application.AnalyticsRevenueViews;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.format.annotation.DateTimeFormat;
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
 * 4.10.3 revenue endpoint (design §5.1 GET /analytics/revenue; 4.10.3
 * delivers over the 4.7 commission_facts read contract): analytics:read only
 * (OWNER/ADMIN; MEMBER 403); query groupBy=day|offer|network|status (default
 * day), dateFrom/dateTo (default last 30 days, max 366 days), currency?,
 * status?, forecast=true?. 200 {meta, rows, totals, forecast?}; 400
 * VALIDATION_FAILED; every response no-store.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/analytics")
public class AnalyticsRevenueController {

    private final AnalyticsRevenueService revenueService;

    public AnalyticsRevenueController(AnalyticsRevenueService revenueService) {
        this.revenueService = revenueService;
    }

    @GetMapping("/revenue")
    public ResponseEntity<AnalyticsRevenueViews.Report> revenue(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String groupBy,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String status,
            @RequestParam(required = false, defaultValue = "false") boolean forecast,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AnalyticsRevenueViews.Report report = revenueService.revenue(
                resolveUserId(jwt), workspaceId, groupBy, dateFrom, dateTo, currency, status, forecast);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(report);
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
