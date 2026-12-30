package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.tracking.application.ReconciliationService;
import com.affiliateos.backend.tracking.application.TrackingViews.ReconciliationRecordView;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Reconciliation snapshot query (4.6 §5.1 #8); tracking:read (OWNER/ADMIN); no-store. */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/reconciliation")
public class ReconciliationController {

    private final ReconciliationService service;

    public ReconciliationController(ReconciliationService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<ReconciliationRecordView>> query(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) UUID campaignId,
            @RequestParam(required = false) UUID offerId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant asOf,
            @RequestParam(required = false) String groupBy,
            @AuthenticationPrincipal Jwt jwt
    ) {
        List<ReconciliationRecordView> records = service.query(workspaceId, resolveUserId(jwt), campaignId, offerId,
                dateFrom, dateTo, asOf, groupBy);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(records);
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
