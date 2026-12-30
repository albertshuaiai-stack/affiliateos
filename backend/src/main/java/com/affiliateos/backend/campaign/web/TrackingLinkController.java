package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.campaign.application.TrackingLinkManagementService;
import com.affiliateos.backend.campaign.application.TrackingLinkView;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class TrackingLinkController {

    private final TrackingLinkManagementService service;

    public TrackingLinkController(TrackingLinkManagementService service) {
        this.service = service;
    }

    @PostMapping("/campaigns/{campaignId}/tracking-links")
    public ResponseEntity<TrackingLinkResponse> createTrackingLink(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @Valid @RequestBody CreateTrackingLinkRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        TrackingLinkView view = service.createTrackingLink(
                workspaceId, resolveUserId(jwt), campaignId, request.destinationUrl(),
                request.placementId(), request.trafficSourceId(), request.utmSource(),
                request.utmMedium(), request.utmCampaign(), request.utmContent(), request.utmTerm());
        return noStore(HttpStatus.CREATED, TrackingLinkResponse.from(view));
    }

    @GetMapping("/campaigns/{campaignId}/tracking-links")
    public ResponseEntity<List<TrackingLinkResponse>> listTrackingLinks(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        List<TrackingLinkResponse> links = service.listTrackingLinks(workspaceId, resolveUserId(jwt), campaignId)
                .stream().map(TrackingLinkResponse::from).toList();
        return noStore(HttpStatus.OK, links);
    }

    @PutMapping("/tracking-links/{linkId}")
    public ResponseEntity<TrackingLinkResponse> updateTrackingLink(
            @PathVariable UUID workspaceId,
            @PathVariable UUID linkId,
            @Valid @RequestBody UpdateTrackingLinkRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        TrackingLinkView view = service.updateTrackingLink(
                workspaceId, resolveUserId(jwt), linkId, request.destinationUrl(), request.utmSource(),
                request.utmMedium(), request.utmCampaign(), request.utmContent(), request.utmTerm(),
                request.status());
        return noStore(HttpStatus.OK, TrackingLinkResponse.from(view));
    }

    private static <T> ResponseEntity<T> noStore(HttpStatus status, T body) {
        return ResponseEntity.status(status)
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
