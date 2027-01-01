package com.affiliateos.backend.commission.web;

import com.affiliateos.backend.commission.application.CommissionAsOfService;
import com.affiliateos.backend.commission.application.CommissionProjectionService;
import com.affiliateos.backend.commission.application.CommissionRecalculationService;
import com.affiliateos.backend.commission.application.CommissionSummaryService;
import com.affiliateos.backend.commission.application.CommissionValidationException;
import com.affiliateos.backend.commission.application.CommissionViews;

import org.springframework.format.annotation.DateTimeFormat;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 4.7 §4.1 summary / as-of / recalculation / projection rebuild:
 * GET /commission-summary (commission:read; dateFrom/dateTo required, metric_date
 * window <= 366 days, all amounts in the original commission currency);
 * GET /commission/reports/as-of (commission:read; asOf required ISO-8601
 * instant, double-time R3-02); POST /commission-recalculations
 * (commission:manage; {offerId?, dateFrom, dateTo}); POST
 * /commission/projection/rebuild (commission:manage; {conversionId? or
 * dateFrom/dateTo?}; default full rebuild). All thin: the application services
 * validate, check permissions, lock/audit; no-store.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class CommissionSummaryController {

    private final CommissionSummaryService summaryService;
    private final CommissionAsOfService asOfService;
    private final CommissionRecalculationService recalculationService;
    private final CommissionProjectionService projectionService;

    public CommissionSummaryController(
            CommissionSummaryService summaryService,
            CommissionAsOfService asOfService,
            CommissionRecalculationService recalculationService,
            CommissionProjectionService projectionService
    ) {
        this.summaryService = summaryService;
        this.asOfService = asOfService;
        this.recalculationService = recalculationService;
        this.projectionService = projectionService;
    }

    public record RecalculationRequest(
            UUID offerId,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo
    ) {
    }

    public record RebuildRequest(
            UUID conversionId,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo
    ) {
    }

    @GetMapping("/commission-summary")
    public ResponseEntity<CommissionViews.SummaryReport> summary(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) UUID offerId,
            @RequestParam(required = false) UUID networkAccountId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(summaryService.summary(
                workspaceId, CommissionWebSupport.actor(jwt), dateFrom, dateTo, currency, offerId, networkAccountId));
    }

    @GetMapping("/commission/reports/as-of")
    public ResponseEntity<CommissionViews.AsOfReport> asOf(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant asOf,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) UUID offerId,
            @RequestParam(required = false) UUID networkAccountId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        if (asOf == null) {
            throw new CommissionValidationException("asOf is required.");
        }
        return CommissionWebSupport.ok(asOfService.asOf(
                workspaceId, CommissionWebSupport.actor(jwt), asOf, dateFrom, dateTo, currency, offerId, networkAccountId));
    }

    @PostMapping("/commission-recalculations")
    public ResponseEntity<CommissionViews.RecalculationResult> recalculate(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) RecalculationRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        if (request == null) {
            throw new CommissionValidationException("request body is required.");
        }
        return CommissionWebSupport.ok(recalculationService.recalc(
                workspaceId, CommissionWebSupport.actor(jwt), request.offerId(),
                request.dateFrom(), request.dateTo()));
    }

    @PostMapping("/commission/projection/rebuild")
    public ResponseEntity<CommissionViews.RebuildResult> rebuild(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) RebuildRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(projectionService.rebuild(
                workspaceId, CommissionWebSupport.actor(jwt),
                request == null ? null : request.conversionId(),
                request == null ? null : request.dateFrom(),
                request == null ? null : request.dateTo()));
    }
}
