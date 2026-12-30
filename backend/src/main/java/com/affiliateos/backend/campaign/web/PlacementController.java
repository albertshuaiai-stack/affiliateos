package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.campaign.application.PlacementManagementService;
import com.affiliateos.backend.campaign.application.PlacementView;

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
public class PlacementController {

    private final PlacementManagementService service;

    public PlacementController(PlacementManagementService service) {
        this.service = service;
    }

    @PostMapping("/campaigns/{campaignId}/placements")
    public ResponseEntity<PlacementResponse> createPlacement(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @Valid @RequestBody CreatePlacementRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        PlacementView view = service.createPlacement(
                workspaceId, resolveUserId(jwt), campaignId, request.sourceId(), request.name(),
                request.placementType(), request.externalPlacementId(), request.country());
        return noStore(HttpStatus.CREATED, PlacementResponse.from(view));
    }

    @GetMapping("/campaigns/{campaignId}/placements")
    public ResponseEntity<List<PlacementResponse>> listPlacements(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        List<PlacementResponse> placements = service.listPlacements(workspaceId, resolveUserId(jwt), campaignId)
                .stream().map(PlacementResponse::from).toList();
        return noStore(HttpStatus.OK, placements);
    }

    @PutMapping("/placements/{placementId}")
    public ResponseEntity<PlacementResponse> updatePlacement(
            @PathVariable UUID workspaceId,
            @PathVariable UUID placementId,
            @Valid @RequestBody UpdatePlacementRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        PlacementView view = service.updatePlacement(
                workspaceId, resolveUserId(jwt), placementId, request.name(),
                request.externalPlacementId(), request.country(), request.status());
        return noStore(HttpStatus.OK, PlacementResponse.from(view));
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
