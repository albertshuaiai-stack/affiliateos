package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.tracking.application.TrackingViews.WebhookTokenView;
import com.affiliateos.backend.tracking.application.WebhookTokenManagementService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Postback token management (4.6 §5.1 #2/#3): POST creates or rotates (the raw
 * token is returned ONLY here, never again; old token invalid immediately);
 * DELETE revokes (hash retained, status REVOKED; inbound requests get 401).
 * tracking:manage (OWNER/ADMIN); audit events never contain the token.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/network-accounts/{accountId}/webhook-token")
public class WebhookTokenController {

    private final WebhookTokenManagementService service;

    public WebhookTokenController(WebhookTokenManagementService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<WebhookTokenView> createOrRotate(
            @PathVariable UUID workspaceId,
            @PathVariable UUID accountId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        WebhookTokenView view = service.createOrRotate(workspaceId, resolveUserId(jwt), accountId);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(view);
    }

    @DeleteMapping
    public ResponseEntity<Void> revoke(
            @PathVariable UUID workspaceId,
            @PathVariable UUID accountId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        service.revoke(workspaceId, resolveUserId(jwt), accountId);
        return ResponseEntity.status(HttpStatus.NO_CONTENT)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .build();
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
