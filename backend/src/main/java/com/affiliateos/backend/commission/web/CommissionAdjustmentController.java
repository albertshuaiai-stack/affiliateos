package com.affiliateos.backend.commission.web;

import com.affiliateos.backend.commission.application.CommissionAdjustmentService;
import com.affiliateos.backend.commission.application.CommissionAdjustmentService.AdjustmentResult;
import com.affiliateos.backend.commission.application.CommissionAdjustmentService.RequestCommand;
import com.affiliateos.backend.commission.application.CommissionPage;
import com.affiliateos.backend.commission.application.CommissionQueryService;
import com.affiliateos.backend.commission.application.CommissionValidationException;
import com.affiliateos.backend.commission.application.CommissionViews;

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
import java.util.UUID;

/**
 * 4.7 §4.1 adjustments: GET /commission-adjustments (commission:read); POST
 * /commission-adjustments (commission:manage; 201 / 200 replay when the
 * Idempotency-Key hits an existing request); POST /{id}/approve|reject
 * (commission:settle; four-eyes); POST /{id}/cancel (commission:manage; only
 * the requester, only PENDING). Thin controller: the application
 * CommissionAdjustmentService checks permissions, locks/validates and audits;
 * the actor is the JWT subject only; no-store on every response.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class CommissionAdjustmentController {

    private final CommissionAdjustmentService adjustmentService;
    private final CommissionQueryService queryService;

    public CommissionAdjustmentController(
            CommissionAdjustmentService adjustmentService,
            CommissionQueryService queryService
    ) {
        this.adjustmentService = adjustmentService;
        this.queryService = queryService;
    }

    public record CreateAdjustmentRequest(
            UUID targetEntryId,
            String kind,
            BigDecimal amount,
            String currency,
            String reason,
            String idempotencyKey
    ) {
    }

    public record NoteRequest(String note) {
    }

    public record ReasonRequest(String reason) {
    }

    @GetMapping("/commission-adjustments")
    public ResponseEntity<CommissionPage<CommissionViews.AdjustmentView>> list(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) UUID conversionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.listAdjustments(
                workspaceId, CommissionWebSupport.actor(jwt), status, kind, conversionId, page, size));
    }

    @PostMapping("/commission-adjustments")
    public ResponseEntity<AdjustmentResult> create(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) CreateAdjustmentRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        if (request == null) {
            throw new CommissionValidationException("request body is required.");
        }
        // kind stays a raw String here (R7: commission.web must not depend on commission.domain);
        // the application service parses/validates it (ADJUSTMENT | REVERSAL) and rejects invalid values with 400.
        AdjustmentResult result = adjustmentService.request(
                workspaceId, CommissionWebSupport.actor(jwt),
                new RequestCommand(request.targetEntryId(), request.kind(), request.amount(), request.currency(),
                        request.reason(), request.idempotencyKey()));
        return CommissionWebSupport.created(result);
    }

    @PostMapping("/commission-adjustments/{adjustmentId}/approve")
    public ResponseEntity<AdjustmentResult> approve(
            @PathVariable UUID workspaceId,
            @PathVariable UUID adjustmentId,
            @RequestBody(required = false) NoteRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(adjustmentService.approve(
                workspaceId, CommissionWebSupport.actor(jwt), adjustmentId,
                request == null ? null : request.note()));
    }

    @PostMapping("/commission-adjustments/{adjustmentId}/reject")
    public ResponseEntity<AdjustmentResult> reject(
            @PathVariable UUID workspaceId,
            @PathVariable UUID adjustmentId,
            @RequestBody(required = false) NoteRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(adjustmentService.reject(
                workspaceId, CommissionWebSupport.actor(jwt), adjustmentId,
                request == null ? null : request.note()));
    }

    @PostMapping("/commission-adjustments/{adjustmentId}/cancel")
    public ResponseEntity<AdjustmentResult> cancel(
            @PathVariable UUID workspaceId,
            @PathVariable UUID adjustmentId,
            @RequestBody(required = false) ReasonRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(adjustmentService.cancel(
                workspaceId, CommissionWebSupport.actor(jwt), adjustmentId,
                request == null ? null : request.reason()));
    }
}
