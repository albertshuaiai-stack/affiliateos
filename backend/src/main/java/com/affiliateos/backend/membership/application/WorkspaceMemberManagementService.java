package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMembershipResponse;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class WorkspaceMemberManagementService {

    private static final String MEMBERS_MANAGE = "members:manage";
    private static final String ROLES_MANAGE = "roles:manage";
    private static final String TRANSFER_OWNERSHIP =
            "workspace:transfer_ownership";

    private static final String OWNER_ROLE_CODE = "OWNER";
    private static final String ADMIN_ROLE_CODE = "ADMIN";
    private static final String MEMBER_ROLE_CODE = "MEMBER";
    private static final Set<String> ASSIGNABLE_ROLE_CODES =
            Set.of(OWNER_ROLE_CODE, ADMIN_ROLE_CODE, MEMBER_ROLE_CODE);

    private static final String MEMBERSHIP_RESOURCE = "WORKSPACE_MEMBERSHIP";
    private static final String SUSPENDED_ACTION =
            "WORKSPACE_MEMBER_SUSPENDED";
    private static final String REACTIVATED_ACTION =
            "WORKSPACE_MEMBER_REACTIVATED";
    private static final String REMOVED_ACTION = "WORKSPACE_MEMBER_REMOVED";
    private static final String LEFT_ACTION = "WORKSPACE_MEMBER_LEFT";
    private static final String ROLES_UPDATED_ACTION =
            "WORKSPACE_MEMBER_ROLES_UPDATED";

    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final RoleRepository roleRepository;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;

    public WorkspaceMemberManagementService(
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository membershipRepository,
            RoleRepository roleRepository,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService
    ) {
        this.workspaceRepository = workspaceRepository;
        this.membershipRepository = membershipRepository;
        this.roleRepository = roleRepository;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public WorkspaceMembershipResponse suspendMember(
            UUID workspaceId,
            UUID actorUserId,
            UUID targetUserId
    ) {
        requireIds(workspaceId, actorUserId, targetUserId);

        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                MEMBERS_MANAGE
        );

        WorkspaceMembership target = lockTarget(workspaceId, targetUserId);

        if (actorUserId.equals(targetUserId)) {
            // Self-suspension is not a supported operation.
            throw new InvalidWorkspaceMembershipOperationException();
        }

        assertActorMayManageTarget(actorUserId, workspaceId, target, false);

        if (target.getStatus() != MembershipStatus.ACTIVE) {
            throw new InvalidWorkspaceMembershipOperationException();
        }

        long effectiveOwnersBefore = countEffectiveOwners(workspaceId);
        target.suspend();
        membershipRepository.flush();
        assertOwnerRemains(workspaceId, effectiveOwnersBefore);

        audit(
                actorUserId,
                workspaceId,
                SUSPENDED_ACTION,
                target,
                Map.of("targetUserId", targetUserId.toString())
        );

        return WorkspaceMembershipResponse.from(target);
    }

    @Transactional
    public WorkspaceMembershipResponse reactivateMember(
            UUID workspaceId,
            UUID actorUserId,
            UUID targetUserId
    ) {
        requireIds(workspaceId, actorUserId, targetUserId);

        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                MEMBERS_MANAGE
        );

        WorkspaceMembership target = lockTarget(workspaceId, targetUserId);

        assertActorMayManageTarget(actorUserId, workspaceId, target, false);

        if (target.getStatus() != MembershipStatus.SUSPENDED) {
            throw new InvalidWorkspaceMembershipOperationException();
        }

        // Reactivation never reduces the number of effective owners.
        target.reactivate();

        audit(
                actorUserId,
                workspaceId,
                REACTIVATED_ACTION,
                target,
                Map.of("targetUserId", targetUserId.toString())
        );

        return WorkspaceMembershipResponse.from(target);
    }

    @Transactional
    public WorkspaceMembershipResponse removeMember(
            UUID workspaceId,
            UUID actorUserId,
            UUID targetUserId
    ) {
        requireIds(workspaceId, actorUserId, targetUserId);

        if (actorUserId.equals(targetUserId)) {
            return leaveWorkspace(workspaceId, actorUserId);
        }

        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                MEMBERS_MANAGE
        );

        WorkspaceMembership target = lockTarget(workspaceId, targetUserId);

        assertActorMayManageTarget(actorUserId, workspaceId, target, false);

        if (target.getStatus() != MembershipStatus.ACTIVE
                && target.getStatus() != MembershipStatus.SUSPENDED) {
            throw new InvalidWorkspaceMembershipOperationException();
        }

        long effectiveOwnersBefore = countEffectiveOwners(workspaceId);
        target.remove();
        membershipRepository.flush();
        assertOwnerRemains(workspaceId, effectiveOwnersBefore);

        audit(
                actorUserId,
                workspaceId,
                REMOVED_ACTION,
                target,
                Map.of("targetUserId", targetUserId.toString())
        );

        return WorkspaceMembershipResponse.from(target);
    }

    @Transactional
    public WorkspaceMembershipResponse updateRoles(
            UUID workspaceId,
            UUID actorUserId,
            UUID targetUserId,
            Collection<String> roleCodes
    ) {
        requireIds(workspaceId, actorUserId, targetUserId);

        Set<String> requestedRoleCodes = normalizeRoleCodes(roleCodes);

        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                ROLES_MANAGE
        );

        WorkspaceMembership target = lockTarget(workspaceId, targetUserId);

        if (target.getStatus() != MembershipStatus.ACTIVE) {
            throw new InvalidWorkspaceMembershipOperationException();
        }

        List<String> rolesBefore = roleCodesOf(target);
        List<String> rolesAfter = requestedRoleCodes.stream().sorted().toList();

        if (rolesBefore.equals(rolesAfter)) {
            // No-op: return before the target-protection / transfer gate;
            // no mutation, no flush, no audit.
            return WorkspaceMembershipResponse.from(target);
        }

        // Any role change touching OWNER, and any result set containing
        // ADMIN, requires workspace:transfer_ownership. An ADMIN can thus
        // only adjust MEMBER-only targets within MEMBER-only roles.
        boolean rolesRequireTransferOwnership = rolesBefore.contains(OWNER_ROLE_CODE)
                || rolesAfter.contains(OWNER_ROLE_CODE)
                || rolesAfter.contains(ADMIN_ROLE_CODE);

        assertActorMayManageTarget(
                actorUserId,
                workspaceId,
                target,
                rolesRequireTransferOwnership
        );

        Set<Role> newRoles = new HashSet<>();
        for (String roleCode : requestedRoleCodes) {
            Role role = roleRepository.findByCode(roleCode)
                    .orElseThrow(() -> new IllegalStateException(
                            "Workspace role is missing: " + roleCode
                    ));
            newRoles.add(role);
        }

        long effectiveOwnersBefore = countEffectiveOwners(workspaceId);
        target.replaceRoles(newRoles);
        membershipRepository.flush();
        assertOwnerRemains(workspaceId, effectiveOwnersBefore);

        audit(
                actorUserId,
                workspaceId,
                ROLES_UPDATED_ACTION,
                target,
                Map.of(
                        "targetUserId", targetUserId.toString(),
                        "rolesBefore", rolesBefore,
                        "rolesAfter", rolesAfter
                )
        );

        return WorkspaceMembershipResponse.from(target);
    }

    private WorkspaceMembershipResponse leaveWorkspace(
            UUID workspaceId,
            UUID actorUserId
    ) {
        // Self-leave does not require members:manage (and therefore skips the
        // locking permission check), so workspace and membership state are
        // validated explicitly here.
        Workspace workspace = workspaceRepository.findByIdForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);

        if (workspace.getStatus() != WorkspaceStatus.ACTIVE) {
            throw new WorkspaceAccessDeniedException();
        }

        WorkspaceMembership self = membershipRepository
                .findByWorkspaceAndUserForUpdate(workspaceId, actorUserId)
                .orElseThrow(WorkspaceAccessDeniedException::new);

        if (self.getStatus() != MembershipStatus.ACTIVE) {
            throw new InvalidWorkspaceMembershipOperationException();
        }

        long effectiveOwnersBefore = countEffectiveOwners(workspaceId);
        self.remove();
        membershipRepository.flush();
        assertOwnerRemains(workspaceId, effectiveOwnersBefore);

        audit(
                actorUserId,
                workspaceId,
                LEFT_ACTION,
                self,
                Map.of("targetUserId", actorUserId.toString())
        );

        return WorkspaceMembershipResponse.from(self);
    }

    private void assertActorMayManageTarget(
            UUID actorUserId,
            UUID workspaceId,
            WorkspaceMembership target,
            boolean rolesRequireTransferOwnership
    ) {
        boolean self = actorUserId.equals(target.getUser().getId());
        boolean privilegedTarget = hasRole(target, OWNER_ROLE_CODE)
                || hasRole(target, ADMIN_ROLE_CODE);

        // OWNER targets, ADMIN targets, any change touching the OWNER role and
        // any result set that would contain the ADMIN role require
        // workspace:transfer_ownership (only OWNER holds it). An ADMIN can
        // only manage MEMBER-only targets within MEMBER-only roles.
        if (rolesRequireTransferOwnership || (!self && privilegedTarget)) {
            authorizationService.requirePermissionForUpdate(
                    actorUserId,
                    workspaceId,
                    TRANSFER_OWNERSHIP
            );
        }
    }

    private void assertOwnerRemains(
            UUID workspaceId,
            long effectiveOwnersBefore
    ) {
        long effectiveOwnersAfter = membershipRepository
                .countEffectiveActiveOwnersByWorkspaceId(workspaceId);

        // Only a change from "some effective owners" to "none" is rejected.
        // A workspace that already has no effective owner is outside this
        // guard (a dead state that must be repaired operationally).
        if (effectiveOwnersBefore > 0 && effectiveOwnersAfter == 0) {
            throw new LastWorkspaceOwnerProtectionException();
        }
    }

    private long countEffectiveOwners(UUID workspaceId) {
        return membershipRepository
                .countEffectiveActiveOwnersByWorkspaceId(workspaceId);
    }

    private boolean hasRole(WorkspaceMembership membership, String roleCode) {
        return membership.getRoles().stream()
                .anyMatch(role -> roleCode.equals(role.getCode()));
    }

    private List<String> roleCodesOf(WorkspaceMembership membership) {
        return membership.getRoles().stream()
                .map(Role::getCode)
                .sorted()
                .toList();
    }

    private Set<String> normalizeRoleCodes(Collection<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            throw new MemberRolesRequiredException();
        }

        Set<String> normalized = new HashSet<>();
        for (String roleCode : roleCodes) {
            if (roleCode == null || roleCode.isBlank()
                    || !ASSIGNABLE_ROLE_CODES.contains(roleCode.trim())) {
                throw new InvalidWorkspaceRoleException();
            }
            normalized.add(roleCode.trim());
        }

        return normalized;
    }

    private Workspace lockWorkspace(UUID workspaceId) {
        return workspaceRepository.findByIdForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
    }

    private WorkspaceMembership lockTarget(
            UUID workspaceId,
            UUID targetUserId
    ) {
        return membershipRepository
                .findByWorkspaceAndUserForUpdate(workspaceId, targetUserId)
                .orElseThrow(WorkspaceMemberNotFoundException::new);
    }

    private void audit(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            WorkspaceMembership target,
            Map<String, Object> metadata
    ) {
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                action,
                MEMBERSHIP_RESOURCE,
                target.getId().toString(),
                metadata
        );
    }

    private void requireIds(
            UUID workspaceId,
            UUID actorUserId,
            UUID targetUserId
    ) {
        Objects.requireNonNull(workspaceId, "Workspace ID cannot be null.");
        Objects.requireNonNull(actorUserId, "Actor user ID cannot be null.");
        Objects.requireNonNull(targetUserId, "Target user ID cannot be null.");
    }
}
