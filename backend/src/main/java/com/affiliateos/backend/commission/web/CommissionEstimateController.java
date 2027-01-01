package com.affiliateos.backend.commission.web;

import com.affiliateos.backend.commission.application.CommissionPage;
import com.affiliateos.backend.commission.application.CommissionQueryService;
import com.affiliateos.backend.commission.application.CommissionViews;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** 4.7 §4.1: GET /commission-estimates (estimates are not ledger facts); commission:read; no-store. */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class CommissionEstimateController {

    private final CommissionQueryService queryService;

    public CommissionEstimateController(CommissionQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/commission-estimates")
    public ResponseEntity<CommissionPage<CommissionViews.EstimateView>> list(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) UUID conversionId,
            @RequestParam(required = false) UUID offerId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String currency,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return CommissionWebSupport.ok(queryService.listEstimates(
                workspaceId, CommissionWebSupport.actor(jwt), conversionId, offerId, status, currency, page, size));
    }
}
