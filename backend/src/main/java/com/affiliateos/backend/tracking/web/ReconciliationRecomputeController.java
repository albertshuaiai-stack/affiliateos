package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.tracking.application.ReconciliationRecomputeService;
import com.affiliateos.backend.tracking.application.TrackingViews.ReconciliationRunView;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * D2 manual reconciliation recompute trigger (4.6.x, Phase A acceptance
 * chain): POST /api/v1/workspaces/{ws}/tracking/reconciliation/recompute.
 * Body {dateFrom, dateTo} (both required, ISO dates, dateFrom &lt;= dateTo,
 * window &lt;= 366 days; same date semantics as GET /reconciliation). Requires
 * tracking:manage (OWNER/ADMIN; MEMBER 403 WORKSPACE_ACCESS_DENIED; missing or
 * inactive workspace is indistinguishable). Synchronous 200 with the
 * ReconciliationRunView {runId, windowFrom, windowTo, asOf, trigger, status,
 * cellCount, flaggedCount}; no-store. No new migration; no 4.9 scheduler
 * changes (scheduled_jobs stay unmaterialized until 4.9 Phase 3).
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/tracking/reconciliation")
public class ReconciliationRecomputeController {

    private final ReconciliationRecomputeService service;

    public ReconciliationRecomputeController(ReconciliationRecomputeService service) {
        this.service = service;
    }

    @PostMapping("/recompute")
    public ResponseEntity<ReconciliationRunView> recompute(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) ReconciliationRecomputeRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        ReconciliationRunView run = service.recompute(
                resolveUserId(jwt), workspaceId,
                request == null ? null : request.dateFrom(),
                request == null ? null : request.dateTo());
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(run);
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
