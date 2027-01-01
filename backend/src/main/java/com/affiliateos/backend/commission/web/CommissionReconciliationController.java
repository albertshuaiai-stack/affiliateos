package com.affiliateos.backend.commission.web;

import com.affiliateos.backend.commission.application.CommissionPage;
import com.affiliateos.backend.commission.application.CommissionQueryService;
import com.affiliateos.backend.commission.application.CommissionReconciliationService;
import com.affiliateos.backend.commission.application.CommissionReconciliationService.CreateCommand;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * 4.7 §4.1 commission reconciliations: GET /commission-reconciliations and
 * /{recordId} (commission:read); POST /commission-reconciliations
 * (commission:settle; 201 record with immutable amount snapshots); POST
 * /{recordId}/resolve (commission:settle; resolution RESOLVED|IGNORED + note).
 * The application CommissionReconciliationService checks permissions, locks,
 * validates and audits, and returns the ReconciliationRecordView; no-store on
 * all responses.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class CommissionReconciliationController {

    private final CommissionReconciliationService reconciliationService;
    private final CommissionQueryService queryService;

    public CommissionReconciliationController(
            CommissionReconciliationService reconciliationService,
            CommissionQueryService queryService
    ) {
        this.reconciliationService = reconciliationService;
        this.queryService = queryService;
    }

    public record CreateReconciliationRequest(
            UUID networkAccountId,
            String currency,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
            String comparisonScope,
            UUID settlementId,
            String externalSettlementId,
            BigDecimal platformReportedAmount,
            String platformReportedCurrency,
            Integer platformReportedTransactionCount,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant asOf,
            Map<String, Object> differenceDetails,
            UUID runId
    ) {
    }

    public record ResolveReconciliationRequest(String resolution, String note) {
    }

    @GetMapping("/commission-reconciliations")
    public ResponseEntity<CommissionPage<CommissionViews.ReconciliationRecordView>> list(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID networkAccountId,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) UUID settlementId,
            @RequestParam(required = false) String comparisonScope,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.listReconciliations(
                workspaceId, CommissionWebSupport.actor(jwt), status, networkAccountId, currency,
                settlementId, comparisonScope, periodFrom, periodTo, page, size));
    }

    @GetMapping("/commission-reconciliations/{recordId}")
    public ResponseEntity<CommissionViews.ReconciliationRecordView> get(
            @PathVariable UUID workspaceId,
            @PathVariable UUID recordId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.getReconciliation(
                workspaceId, CommissionWebSupport.actor(jwt), recordId));
    }

    @PostMapping("/commission-reconciliations")
    public ResponseEntity<CommissionViews.ReconciliationRecordView> create(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) CreateReconciliationRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        if (request == null) {
            throw new CommissionValidationException("request body is required.");
        }
        return CommissionWebSupport.created(reconciliationService.create(
                workspaceId, CommissionWebSupport.actor(jwt),
                new CreateCommand(request.networkAccountId(), request.currency(),
                        request.periodStart(), request.periodEnd(), request.comparisonScope(),
                        request.settlementId(), request.externalSettlementId(),
                        request.platformReportedAmount(), request.platformReportedCurrency(),
                        request.platformReportedTransactionCount(), request.asOf(),
                        request.differenceDetails(), request.runId())));
    }

    @PostMapping("/commission-reconciliations/{recordId}/resolve")
    public ResponseEntity<CommissionViews.ReconciliationRecordView> resolve(
            @PathVariable UUID workspaceId,
            @PathVariable UUID recordId,
            @RequestBody(required = false) ResolveReconciliationRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        if (request == null) {
            throw new CommissionValidationException("request body is required.");
        }
        return CommissionWebSupport.ok(reconciliationService.resolve(
                workspaceId, CommissionWebSupport.actor(jwt), recordId,
                request.resolution(), request.note()));
    }
}
