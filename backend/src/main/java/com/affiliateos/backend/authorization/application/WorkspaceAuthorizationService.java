package com.affiliateos.backend.authorization.application;

import com.affiliateos.backend.authorization.infrastructure.WorkspaceAuthorizationRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class WorkspaceAuthorizationService {

    private final WorkspaceAuthorizationRepository authorizationRepository;

    public WorkspaceAuthorizationService(
            WorkspaceAuthorizationRepository authorizationRepository
    ) {
        this.authorizationRepository = authorizationRepository;
    }

    @Transactional(readOnly = true)
    public void requirePermission(
            UUID userId,
            UUID workspaceId,
            String permissionCode
    ) {
        if (userId == null
                || workspaceId == null
                || permissionCode == null
                || permissionCode.isBlank()) {
            throw new WorkspaceAccessDeniedException();
        }

        boolean authorized =
                authorizationRepository.existsActiveMembershipWithPermission(
                        userId,
                        workspaceId,
                        permissionCode
                );

        if (!authorized) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
