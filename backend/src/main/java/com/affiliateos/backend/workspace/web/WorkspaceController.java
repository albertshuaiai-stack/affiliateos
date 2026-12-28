package com.affiliateos.backend.workspace.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.workspace.application.WorkspaceCreationService;
import com.affiliateos.backend.workspace.application.WorkspaceQueryService;
import com.affiliateos.backend.workspace.domain.Workspace;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceController {

    private final WorkspaceCreationService workspaceCreationService;
    private final WorkspaceQueryService workspaceQueryService;

    public WorkspaceController(
            WorkspaceCreationService workspaceCreationService,
            WorkspaceQueryService workspaceQueryService
    ) {
        this.workspaceCreationService = workspaceCreationService;
        this.workspaceQueryService = workspaceQueryService;
    }

    @GetMapping
    public ResponseEntity<List<WorkspaceResponse>> listWorkspaces(
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);

        List<WorkspaceResponse> response =
                workspaceQueryService.listAccessibleWorkspaces(userId)
                        .stream()
                        .map(WorkspaceResponse::from)
                        .toList();

        return ResponseEntity.ok(response);
    }

    @GetMapping("/{workspaceId}")
    public ResponseEntity<WorkspaceResponse> getWorkspace(
            @PathVariable UUID workspaceId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);

        Workspace workspace = workspaceQueryService.getAccessibleWorkspace(
                userId,
                workspaceId
        );

        return ResponseEntity.ok(WorkspaceResponse.from(workspace));
    }

    @PostMapping
    public ResponseEntity<WorkspaceResponse> createWorkspace(
            @Valid @RequestBody CreateWorkspaceRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);

        Workspace workspace = workspaceCreationService.createWorkspace(
                userId,
                request.name()
        );

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(WorkspaceResponse.from(workspace));
    }

    private UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
