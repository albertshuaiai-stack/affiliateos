package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.AnalyticsAnomalyQueryService;
import com.affiliateos.backend.analytics.application.AnalyticsAnomalyView;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 4.10.5 anomaly endpoints (design §5.1): GET /anomalies (analytics:read;
 * status/ruleCode/metricCode/dateFrom/dateTo/page/size) and POST
 * /anomalies/{id}/acknowledge | resolve | dismiss (analytics:manage; optional
 * {"note": "..."}). All responses are no-store; 404 ANALYTICS_ANOMALY_NOT_FOUND
 * for missing/cross-workspace ids; 409 INVALID_ANALYTICS_STATE for forbidden
 * transitions (e.g. acknowledge on a non-OPEN row, any action on RESOLVED /
 * DISMISSED).
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/analytics")
public class AnalyticsAnomalyController {

    private final AnalyticsAnomalyQueryService queryService;

    public AnalyticsAnomalyController(AnalyticsAnomalyQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/anomalies")
    public ResponseEntity<AnomalyPageResponse> listAnomalies(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String ruleCode,
            @RequestParam(required = false) String metricCode,
            @RequestParam(required = false) LocalDate dateFrom,
            @RequestParam(required = false) LocalDate dateTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<AnalyticsAnomalyView> result = queryService.listAnomalies(
                resolveUserId(jwt), workspaceId, status, ruleCode, metricCode,
                dateFrom, dateTo, page, size);
        return noStore(AnomalyPageResponse.from(result));
    }

    @PostMapping("/anomalies/{anomalyId}/acknowledge")
    public ResponseEntity<AnalyticsAnomalyView> acknowledge(
            @PathVariable UUID workspaceId,
            @PathVariable UUID anomalyId,
            @RequestBody(required = false) AnomalyActionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(queryService.acknowledge(
                resolveUserId(jwt), workspaceId, anomalyId, request == null ? null : request.note()));
    }

    @PostMapping("/anomalies/{anomalyId}/resolve")
    public ResponseEntity<AnalyticsAnomalyView> resolve(
            @PathVariable UUID workspaceId,
            @PathVariable UUID anomalyId,
            @RequestBody(required = false) AnomalyActionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(queryService.resolve(
                resolveUserId(jwt), workspaceId, anomalyId, request == null ? null : request.note()));
    }

    @PostMapping("/anomalies/{anomalyId}/dismiss")
    public ResponseEntity<AnalyticsAnomalyView> dismiss(
            @PathVariable UUID workspaceId,
            @PathVariable UUID anomalyId,
            @RequestBody(required = false) AnomalyActionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(queryService.dismiss(
                resolveUserId(jwt), workspaceId, anomalyId, request == null ? null : request.note()));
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
