package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.campaign.application.TrafficSourceQueryService;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/traffic-sources")
public class TrafficSourceController {

    private final TrafficSourceQueryService service;

    public TrafficSourceController(TrafficSourceQueryService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<TrafficSourceResponse>> listTrafficSources(
            @PathVariable UUID workspaceId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId;
        try {
            actorUserId = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
        List<TrafficSourceResponse> sources = service.listTrafficSources(workspaceId, actorUserId)
                .stream().map(TrafficSourceResponse::from).toList();
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(sources);
    }
}
