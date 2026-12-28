package com.affiliateos.backend.authorization.application;

import com.affiliateos.backend.authorization.infrastructure.WorkspaceAuthorizationRepository;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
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
        validateArguments(userId, workspaceId, permissionCode);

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

    /*
     * Read-only, non-locking permission probe. Same semantics as
     * requirePermission(): workspace, user and membership must be ACTIVE, and
     * the user's roles must grant the permission. Only for presentation
     * decisions (email masking, includeRemoved); never use as a write gate.
     */
    @Transactional(readOnly = true)
    public boolean hasPermission(
            UUID userId,
            UUID workspaceId,
            String permissionCode
    ) {
        validateArguments(userId, workspaceId, permissionCode);

        return authorizationRepository.existsActiveMembershipWithPermission(
                userId,
                workspaceId,
                permissionCode
        );
    }

    /*
     * Write-flow authorization: lock the actor's membership row and evaluate
     * the permission from that locked membership, so a concurrent revocation
     * cannot slip in between the permission check and the write.
     *
     * Caller must already hold the Workspace lock and run inside a transaction.
     * Lock order: Workspace -> Actor Membership -> (target rows).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requirePermissionForUpdate(
            UUID userId,
            UUID workspaceId,
            String permissionCode
    ) {
        validateArguments(userId, workspaceId, permissionCode);

        WorkspaceMembership membership = authorizationRepository
                .findMembershipForUpdate(workspaceId, userId)
                .orElseThrow(WorkspaceAccessDeniedException::new);

        boolean authorized = membership.getStatus() == MembershipStatus.ACTIVE
                && membership.getWorkspace() != null
                && membership.getWorkspace().getStatus() == WorkspaceStatus.ACTIVE
                && membership.getUser() != null
                && membership.getUser().isActive()
                && hasPermission(membership, permissionCode);

        if (!authorized) {
            throw new WorkspaceAccessDeniedException();
        }
    }

    private boolean hasPermission(
            WorkspaceMembership membership,
            String permissionCode
    ) {
        return membership.getRoles().stream()
                .flatMap(role -> role.getPermissions().stream())
                .anyMatch(permission -> permissionCode.equals(permission.getCode()));
    }

    private void validateArguments(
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
    }
}
