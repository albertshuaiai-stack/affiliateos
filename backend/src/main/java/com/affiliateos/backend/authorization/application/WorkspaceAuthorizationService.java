package com.affiliateos.backend.authorization.application;

import com.affiliateos.backend.authorization.domain.Permission;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.WorkspaceAuthorizationRepository;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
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
     * G1 permission context: effective role codes and effective permission
     * codes of the actor's membership in one workspace. Same gate as
     * requirePermission(): the workspace, the user and the membership must
     * all be ACTIVE, otherwise access is denied. Missing workspace, missing
     * membership and inactive membership are indistinguishable (unified 403,
     * no existence leak). Read-only; the caller's identity must come from the
     * authenticated JWT subject.
     */
    @Transactional(readOnly = true)
    public WorkspaceAccessSnapshot getAccessSnapshot(
            UUID userId,
            UUID workspaceId
    ) {
        validateArguments(userId, workspaceId);

        WorkspaceMembership membership = authorizationRepository
                .findMembershipWithRoles(workspaceId, userId)
                .orElseThrow(WorkspaceAccessDeniedException::new);

        boolean active = membership.getStatus() == MembershipStatus.ACTIVE
                && membership.getWorkspace() != null
                && membership.getWorkspace().getStatus() == WorkspaceStatus.ACTIVE
                && membership.getUser() != null
                && membership.getUser().isActive();

        if (!active) {
            throw new WorkspaceAccessDeniedException();
        }

        List<String> roleCodes = membership.getRoles().stream()
                .map(Role::getCode)
                .sorted()
                .toList();

        List<String> permissionCodes = membership.getRoles().stream()
                .flatMap(role -> role.getPermissions().stream())
                .map(Permission::getCode)
                .distinct()
                .sorted()
                .toList();

        return new WorkspaceAccessSnapshot(
                workspaceId,
                membership.getStatus().name(),
                roleCodes,
                permissionCodes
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

    /*
     * 4.12 usage quota alerts: ACTIVE users of a workspace that currently hold
     * the given permission (e.g. usage:read -> OWNER/ADMIN). Read-only.
     */
    @Transactional(readOnly = true)
    public List<UUID> findActiveUserIdsWithPermission(
            UUID workspaceId,
            String permissionCode
    ) {
        if (workspaceId == null || permissionCode == null || permissionCode.isBlank()) {
            return List.of();
        }
        return authorizationRepository.findActiveUserIdsWithPermission(
                workspaceId,
                permissionCode
        );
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
            UUID workspaceId
    ) {
        if (userId == null || workspaceId == null) {
            throw new WorkspaceAccessDeniedException();
        }
    }

    private void validateArguments(
            UUID userId,
            UUID workspaceId,
            String permissionCode
    ) {
        validateArguments(userId, workspaceId);

        if (permissionCode == null || permissionCode.isBlank()) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
