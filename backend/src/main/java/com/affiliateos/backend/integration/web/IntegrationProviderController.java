package com.affiliateos.backend.integration.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.integration.application.IntegrationProviderQueryService;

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
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class IntegrationProviderController {

    private final IntegrationProviderQueryService queryService;

    public IntegrationProviderController(
            IntegrationProviderQueryService queryService
    ) {
        this.queryService = queryService;
    }

    @GetMapping("/integration-providers")
    public ResponseEntity<List<IntegrationProviderResponse>> listProviders(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String kind,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        List<IntegrationProviderResponse> response = queryService
                .listActiveProviders(userId, workspaceId, kind)
                .stream()
                .map(IntegrationProviderResponse::from)
                .toList();
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(response);
    }

    static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
