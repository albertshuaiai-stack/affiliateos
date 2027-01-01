package com.affiliateos.backend.commission.web;

import com.affiliateos.backend.commission.application.CommissionPage;
import com.affiliateos.backend.commission.application.CommissionQueryService;
import com.affiliateos.backend.commission.application.CommissionViews;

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

/** 4.7 §4.1: GET /commission-transactions and /commission-transactions/{entryId}; commission:read; no-store. */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class CommissionTransactionController {

    private final CommissionQueryService queryService;

    public CommissionTransactionController(CommissionQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/commission-transactions")
    public ResponseEntity<CommissionPage<CommissionViews.TransactionSummary>> list(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String entryType,
            @RequestParam(required = false) UUID conversionId,
            @RequestParam(required = false) UUID offerId,
            @RequestParam(required = false) UUID campaignId,
            @RequestParam(required = false) UUID networkAccountId,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID settlementId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.listTransactions(
                workspaceId, CommissionWebSupport.actor(jwt), entryType, conversionId, offerId, campaignId,
                networkAccountId, currency, status, settlementId, dateFrom, dateTo, page, size));
    }

    @GetMapping("/commission-transactions/{entryId}")
    public ResponseEntity<CommissionViews.TransactionDetail> get(
            @PathVariable UUID workspaceId,
            @PathVariable UUID entryId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.getTransaction(
                workspaceId, CommissionWebSupport.actor(jwt), entryId));
    }
}
