package com.affiliateos.backend.workspace.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessSnapshot;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Read-side facade for the G1 permission context endpoint. The gate and the
 * effective role/permission resolution live in
 * {@link WorkspaceAuthorizationService#getAccessSnapshot(UUID, UUID)}.
 */
@Service
public class WorkspaceAccessQueryService {

    private final WorkspaceAuthorizationService authorizationService;

    public WorkspaceAccessQueryService(
            WorkspaceAuthorizationService authorizationService
    ) {
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public WorkspaceAccessSnapshot getMyAccess(
            UUID userId,
            UUID workspaceId
    ) {
        return authorizationService.getAccessSnapshot(userId, workspaceId);
    }
}
