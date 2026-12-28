package com.affiliateos.backend.workspace.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class WorkspaceQueryService {

    private static final String WORKSPACE_READ = "workspace:read";

    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public WorkspaceQueryService(
            WorkspaceRepository workspaceRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.workspaceRepository = workspaceRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public List<Workspace> listAccessibleWorkspaces(UUID userId) {
        if (userId == null) {
            throw new WorkspaceAccessDeniedException();
        }

        return workspaceRepository.findAccessibleWorkspaces(
                userId,
                WORKSPACE_READ
        );
    }

    @Transactional(readOnly = true)
    public Workspace getAccessibleWorkspace(
            UUID userId,
            UUID workspaceId
    ) {
        authorizationService.requirePermission(
                userId,
                workspaceId,
                WORKSPACE_READ
        );

        return workspaceRepository.findById(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
