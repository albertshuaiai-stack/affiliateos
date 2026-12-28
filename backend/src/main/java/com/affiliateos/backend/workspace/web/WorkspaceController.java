package com.affiliateos.backend.workspace.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.workspace.application.WorkspaceCreationService;
import com.affiliateos.backend.workspace.domain.Workspace;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceController {

    private final WorkspaceCreationService workspaceCreationService;

    public WorkspaceController(
            WorkspaceCreationService workspaceCreationService
    ) {
        this.workspaceCreationService = workspaceCreationService;
    }

    @PostMapping
    public ResponseEntity<WorkspaceResponse> createWorkspace(
            @Valid @RequestBody CreateWorkspaceRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId;

        try {
            userId = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }

        Workspace workspace = workspaceCreationService.createWorkspace(
                userId,
                request.name()
        );

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(WorkspaceResponse.from(workspace));
    }
}
