package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.AffiliateNetworkQueryService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/affiliate-networks")
public class AffiliateNetworkController {

    private final AffiliateNetworkQueryService queryService;

    public AffiliateNetworkController(AffiliateNetworkQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseEntity<List<AffiliateNetworkResponse>> listNetworks(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);

        List<AffiliateNetworkResponse> response = queryService
                .listNetworks(workspaceId, actorUserId, status)
                .stream()
                .map(AffiliateNetworkResponse::from)
                .toList();

        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(response);
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
