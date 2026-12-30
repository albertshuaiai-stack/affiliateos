package com.affiliateos.backend.workspace.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAccessSnapshot;
import com.affiliateos.backend.workspace.application.WorkspaceAccessQueryService;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * G1 permission context endpoint: "my effective roles and permissions in
 * this workspace". The actor identity is taken from the authenticated JWT
 * subject only; there is no request parameter, header or body that can
 * select another user.
 */
@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceMeController {

    private final WorkspaceAccessQueryService accessQueryService;

    public WorkspaceMeController(
            WorkspaceAccessQueryService accessQueryService
    ) {
        this.accessQueryService = accessQueryService;
    }

    @GetMapping("/{workspaceId}/me")
    public ResponseEntity<WorkspaceMeResponse> getMyWorkspaceAccess(
            @PathVariable UUID workspaceId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);

        WorkspaceAccessSnapshot snapshot =
                accessQueryService.getMyAccess(userId, workspaceId);

        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(WorkspaceMeResponse.from(snapshot));
    }

    private UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
