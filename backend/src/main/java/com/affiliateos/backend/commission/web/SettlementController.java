package com.affiliateos.backend.commission.web;

import com.affiliateos.backend.commission.application.CommissionPage;
import com.affiliateos.backend.commission.application.CommissionQueryService;
import com.affiliateos.backend.commission.application.CommissionSettlementService;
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

import java.time.LocalDate;
import java.util.UUID;

/**
 * 4.7 §4.1 settlements: GET list/detail (commission:read); POST create
 * (commission:settle, 201 DRAFT); refresh/open/void/close (commission:settle).
 * The application CommissionSettlementService checks permissions, locks,
 * validates and audits, and returns the SettlementDetail view; no-store on all
 * responses.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class SettlementController {

    private final CommissionSettlementService settlementService;
    private final CommissionQueryService queryService;

    public SettlementController(
            CommissionSettlementService settlementService,
            CommissionQueryService queryService
    ) {
        this.settlementService = settlementService;
        this.queryService = queryService;
    }

    public record CreateSettlementRequest(
            UUID networkAccountId,
            String currency,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd
    ) {
    }

    public record VoidRequest(String reason) {
    }

    public record CloseRequest(String note) {
    }

    @GetMapping("/settlements")
    public ResponseEntity<CommissionPage<CommissionViews.SettlementSummary>> list(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID networkAccountId,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.listSettlements(
                workspaceId, CommissionWebSupport.actor(jwt), status, networkAccountId, currency,
                periodFrom, periodTo, page, size));
    }

    @GetMapping("/settlements/{settlementId}")
    public ResponseEntity<CommissionViews.SettlementDetail> get(
            @PathVariable UUID workspaceId,
            @PathVariable UUID settlementId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.getSettlement(
                workspaceId, CommissionWebSupport.actor(jwt), settlementId));
    }

    @PostMapping("/settlements")
    public ResponseEntity<CommissionViews.SettlementDetail> create(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) CreateSettlementRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        if (request == null) {
            throw new CommissionValidationException("request body is required.");
        }
        return CommissionWebSupport.created(settlementService.create(
                workspaceId, CommissionWebSupport.actor(jwt), request.networkAccountId(), request.currency(),
                request.periodStart(), request.periodEnd()));
    }

    @PostMapping("/settlements/{settlementId}/refresh")
    public ResponseEntity<CommissionViews.SettlementDetail> refresh(
            @PathVariable UUID workspaceId,
            @PathVariable UUID settlementId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(settlementService.refresh(
                workspaceId, CommissionWebSupport.actor(jwt), settlementId));
    }

    @PostMapping("/settlements/{settlementId}/open")
    public ResponseEntity<CommissionViews.SettlementDetail> open(
            @PathVariable UUID workspaceId,
            @PathVariable UUID settlementId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(settlementService.open(
                workspaceId, CommissionWebSupport.actor(jwt), settlementId));
    }

    @PostMapping("/settlements/{settlementId}/void")
    public ResponseEntity<CommissionViews.SettlementDetail> voidSettlement(
            @PathVariable UUID workspaceId,
            @PathVariable UUID settlementId,
            @RequestBody(required = false) VoidRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(settlementService.voidSettlement(
                workspaceId, CommissionWebSupport.actor(jwt), settlementId,
                request == null ? null : request.reason()));
    }

    @PostMapping("/settlements/{settlementId}/close")
    public ResponseEntity<CommissionViews.SettlementDetail> close(
            @PathVariable UUID workspaceId,
            @PathVariable UUID settlementId,
            @RequestBody(required = false) CloseRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        // optional {note?} is accepted for forward compatibility; the service close(ws, actor, id) records history
        return CommissionWebSupport.ok(settlementService.close(
                workspaceId, CommissionWebSupport.actor(jwt), settlementId));
    }
}
