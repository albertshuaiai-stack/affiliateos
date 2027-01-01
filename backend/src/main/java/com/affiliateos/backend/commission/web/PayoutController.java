package com.affiliateos.backend.commission.web;

import com.affiliateos.backend.commission.application.CommissionPage;
import com.affiliateos.backend.commission.application.CommissionPayoutService;
import com.affiliateos.backend.commission.application.CommissionPayoutService.PayoutCommand;
import com.affiliateos.backend.commission.application.CommissionQueryService;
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
import java.util.UUID;

/**
 * 4.7 §4.1 payouts: GET /payout-records and /payout-records/{payoutId}
 * (commission:read); POST /settlements/{settlementId}/payouts
 * (commission:settle; 201 payout, settlement -> PARTIALLY_PAID/PAID); POST
 * /payout-records/{payoutId}/void (commission:settle; -> VOIDED). Payouts are
 * manual receipt registrations (4.7: actual receipt = manual payout_records).
 * The application CommissionPayoutService checks permissions, locks, validates
 * and audits, and returns the PayoutView; no-store on all responses.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class PayoutController {

    private final CommissionPayoutService payoutService;
    private final CommissionQueryService queryService;

    public PayoutController(
            CommissionPayoutService payoutService,
            CommissionQueryService queryService
    ) {
        this.payoutService = payoutService;
        this.queryService = queryService;
    }

    public record CreatePayoutRequest(
            BigDecimal amount,
            String currency,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant paidAt,
            String externalPayoutId,
            String method,
            String reference,
            String note
    ) {
    }

    public record VoidPayoutRequest(String reason) {
    }

    @GetMapping("/payout-records")
    public ResponseEntity<CommissionPage<CommissionViews.PayoutView>> list(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) UUID settlementId,
            @RequestParam(required = false) UUID networkAccountId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paidTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.listPayouts(
                workspaceId, CommissionWebSupport.actor(jwt), settlementId, networkAccountId, status,
                paidFrom, paidTo, page, size));
    }

    @GetMapping("/payout-records/{payoutId}")
    public ResponseEntity<CommissionViews.PayoutView> get(
            @PathVariable UUID workspaceId,
            @PathVariable UUID payoutId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.getPayout(
                workspaceId, CommissionWebSupport.actor(jwt), payoutId));
    }

    @PostMapping("/settlements/{settlementId}/payouts")
    public ResponseEntity<CommissionViews.PayoutView> record(
            @PathVariable UUID workspaceId,
            @PathVariable UUID settlementId,
            @RequestBody(required = false) CreatePayoutRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        if (request == null) {
            throw new CommissionValidationException("request body is required.");
        }
        return CommissionWebSupport.created(payoutService.record(
                workspaceId, CommissionWebSupport.actor(jwt), settlementId,
                new PayoutCommand(request.amount(), request.currency(), request.paidAt(),
                        request.externalPayoutId(), request.method(), request.reference(), request.note())));
    }

    @PostMapping("/payout-records/{payoutId}/void")
    public ResponseEntity<CommissionViews.PayoutView> voidPayout(
            @PathVariable UUID workspaceId,
            @PathVariable UUID payoutId,
            @RequestBody(required = false) VoidPayoutRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(payoutService.voidPayout(
                workspaceId, CommissionWebSupport.actor(jwt), payoutId,
                request == null ? null : request.reason()));
    }
}
