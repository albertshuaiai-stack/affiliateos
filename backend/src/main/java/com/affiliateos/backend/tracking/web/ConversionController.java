package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.tracking.application.ConversionViews.ConversionDetail;
import com.affiliateos.backend.tracking.application.ConversionViews.ConversionPage;
import com.affiliateos.backend.tracking.application.ConversionViews.RematchResult;
import com.affiliateos.backend.tracking.application.ConversionViews.StatusHistoryView;
import com.affiliateos.backend.tracking.application.RematchService;
import com.affiliateos.backend.tracking.application.TrackingQueryService;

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
import java.util.List;
import java.util.UUID;

/** Conversion query APIs (4.6 §5.1 #5-7, #13) and rematch (#7); tracking:read/manage (OWNER/ADMIN). */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class ConversionController {

    private final TrackingQueryService queryService;
    private final RematchService rematchService;

    public ConversionController(TrackingQueryService queryService, RematchService rematchService) {
        this.queryService = queryService;
        this.rematchService = rematchService;
    }

    @GetMapping("/conversions")
    public ResponseEntity<ConversionPage> listConversions(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String matchStatus,
            @RequestParam(required = false) UUID campaignId,
            @RequestParam(required = false) UUID offerId,
            @RequestParam(required = false) Boolean isTest,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        ConversionPage result = queryService.listConversions(workspaceId, resolveUserId(jwt), status, matchStatus,
                campaignId, offerId, isTest, dateFrom, dateTo, page, size);
        return noStore(ResponseEntity.ok(), result);
    }

    @GetMapping("/conversions/{conversionId}")
    public ResponseEntity<ConversionDetail> getConversion(
            @PathVariable UUID workspaceId,
            @PathVariable UUID conversionId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        ConversionDetail detail = queryService.getConversion(workspaceId, resolveUserId(jwt), conversionId);
        return noStore(ResponseEntity.ok(), detail);
    }

    @GetMapping("/conversions/{conversionId}/status-history")
    public ResponseEntity<List<StatusHistoryView>> listStatusHistory(
            @PathVariable UUID workspaceId,
            @PathVariable UUID conversionId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        List<StatusHistoryView> history = queryService.listStatusHistory(workspaceId, resolveUserId(jwt), conversionId);
        return noStore(ResponseEntity.ok(), history);
    }

    @PostMapping("/conversions/rematch")
    public ResponseEntity<RematchResult> rematch(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) RematchRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        RematchRequest body = request == null ? new RematchRequest(null, null, null, null) : request;
        RematchResult result = rematchService.rematch(workspaceId, resolveUserId(jwt), body.conversionIds(),
                body.all(), body.dateFrom(), body.dateTo());
        return noStore(ResponseEntity.ok(), result);
    }

    private static <T> ResponseEntity<T> noStore(ResponseEntity.BodyBuilder builder, T body) {
        return builder.header("Cache-Control", "no-store").header("Pragma", "no-cache").body(body);
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
