package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMembershipResponse;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkspaceMemberManagementServiceTests {

    private static final UUID WORKSPACE_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();
    private static final UUID MEMBERSHIP_ID = UUID.randomUUID();

    private static final String MEMBERS_MANAGE = "members:manage";
    private static final String ROLES_MANAGE = "roles:manage";
    private static final String TRANSFER_OWNERSHIP =
            "workspace:transfer_ownership";
    private static final String MEMBERSHIP_RESOURCE = "WORKSPACE_MEMBERSHIP";

    @Mock
    private WorkspaceRepository workspaceRepository;
    @Mock
    private WorkspaceMembershipRepository membershipRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private WorkspaceAuthorizationService authorizationService;
    @Mock
    private AuditLogService auditLogService;

    private Workspace workspace;
    private UserAccount actorUser;
    private UserAccount targetUser;
    private Role ownerRole;
    private Role adminRole;
    private Role memberRole;
    private WorkspaceMemberManagementService service;

    @BeforeEach
    void setUp() {
        workspace = mock(Workspace.class);
        lenient().when(workspace.getId()).thenReturn(WORKSPACE_ID);
        lenient().when(workspace.getStatus()).thenReturn(WorkspaceStatus.ACTIVE);

        actorUser = newUser(ACTOR_ID);
        targetUser = newUser(TARGET_ID);

        ownerRole = newRole("OWNER", "Owner");
        adminRole = newRole("ADMIN", "Admin");
        memberRole = newRole("MEMBER", "Member");

        service = new WorkspaceMemberManagementService(
                workspaceRepository,
                membershipRepository,
                roleRepository,
                authorizationService,
                auditLogService
        );
    }

    @Test
    void shouldSuspendActiveMemberAndAudit() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);
        stubCounts(1L, 1L);

        WorkspaceMembershipResponse response = service.suspendMember(
                WORKSPACE_ID, ACTOR_ID, TARGET_ID);

        assertEquals("SUSPENDED", response.status());
        assertEquals(MembershipStatus.SUSPENDED, target.getStatus());
        assertEquals(Set.of(memberRole), target.getRoles());
        verify(authorizationService).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, MEMBERS_MANAGE);
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                "WORKSPACE_MEMBER_SUSPENDED",
                MEMBERSHIP_RESOURCE,
                MEMBERSHIP_ID.toString(),
                Map.of("targetUserId", TARGET_ID.toString())
        );
        verify(authorizationService, never()).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);
    }

    @Test
    void shouldLockWorkspaceActorThenTargetBeforeMutating() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);
        stubCounts(1L, 1L);

        service.suspendMember(WORKSPACE_ID, ACTOR_ID, TARGET_ID);

        InOrder order = inOrder(
                workspaceRepository,
                authorizationService,
                membershipRepository,
                auditLogService
        );
        order.verify(workspaceRepository).findByIdForUpdate(WORKSPACE_ID);
        order.verify(authorizationService).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, MEMBERS_MANAGE);
        order.verify(membershipRepository)
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, TARGET_ID);
        order.verify(auditLogService).recordSuccess(
                eq(ACTOR_ID),
                eq(WORKSPACE_ID),
                eq("WORKSPACE_MEMBER_SUSPENDED"),
                eq(MEMBERSHIP_RESOURCE),
                eq(MEMBERSHIP_ID.toString()),
                anyMap()
        );
    }

    @Test
    void shouldRejectNonOwnerManagingAdminOrOwnerTarget() {
        for (Role privilegedRole : List.of(adminRole, ownerRole)) {
            WorkspaceMembership target = activeMembership(
                    targetUser, Set.of(privilegedRole, memberRole));
            when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                    .thenReturn(Optional.of(workspace));
            when(membershipRepository
                    .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, TARGET_ID))
                    .thenReturn(Optional.of(target));
            doNothing().when(authorizationService)
                    .requirePermissionForUpdate(
                            ACTOR_ID, WORKSPACE_ID, MEMBERS_MANAGE);
            doThrow(new WorkspaceAccessDeniedException())
                    .when(authorizationService)
                    .requirePermissionForUpdate(
                            ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);

            assertThrows(WorkspaceAccessDeniedException.class, () ->
                    service.suspendMember(WORKSPACE_ID, ACTOR_ID, TARGET_ID));

            assertEquals(MembershipStatus.ACTIVE, target.getStatus());
        }

        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldAllowOwnerToManageOwnerWhenAnotherEffectiveOwnerRemains() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(ownerRole));
        stubLockedTarget(target);
        stubCounts(2L, 2L);

        WorkspaceMembershipResponse response = service.suspendMember(
                WORKSPACE_ID, ACTOR_ID, TARGET_ID);

        assertEquals("SUSPENDED", response.status());
        verify(authorizationService).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);
        verify(auditLogService).recordSuccess(
                eq(ACTOR_ID),
                eq(WORKSPACE_ID),
                eq("WORKSPACE_MEMBER_SUSPENDED"),
                eq(MEMBERSHIP_RESOURCE),
                eq(MEMBERSHIP_ID.toString()),
                anyMap()
        );
    }

    @Test
    void shouldRejectSuspendingTheLastEffectiveOwner() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(ownerRole));
        stubLockedTarget(target);
        stubCounts(1L, 0L);

        assertThrows(LastWorkspaceOwnerProtectionException.class, () ->
                service.suspendMember(WORKSPACE_ID, ACTOR_ID, TARGET_ID));

        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectSuspendingNonActiveMember() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        target.suspend();
        stubLockedTarget(target);

        assertThrows(InvalidWorkspaceMembershipOperationException.class, () ->
                service.suspendMember(WORKSPACE_ID, ACTOR_ID, TARGET_ID));

        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldAllowRemovingMemberWhenWorkspaceAlreadyHasNoEffectiveOwner() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);
        stubCounts(0L, 0L);

        WorkspaceMembershipResponse response = service.removeMember(
                WORKSPACE_ID, ACTOR_ID, TARGET_ID);

        assertEquals("REMOVED", response.status());
        assertEquals(MembershipStatus.REMOVED, target.getStatus());
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                "WORKSPACE_MEMBER_REMOVED",
                MEMBERSHIP_RESOURCE,
                MEMBERSHIP_ID.toString(),
                Map.of("targetUserId", TARGET_ID.toString())
        );
    }

    @Test
    void shouldRemoveSuspendedMemberAndAudit() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        target.suspend();
        stubLockedTarget(target);
        stubCounts(1L, 1L);

        WorkspaceMembershipResponse response = service.removeMember(
                WORKSPACE_ID, ACTOR_ID, TARGET_ID);

        assertEquals("REMOVED", response.status());
        assertEquals(MembershipStatus.REMOVED, target.getStatus());
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                "WORKSPACE_MEMBER_REMOVED",
                MEMBERSHIP_RESOURCE,
                MEMBERSHIP_ID.toString(),
                Map.of("targetUserId", TARGET_ID.toString())
        );
    }

    @Test
    void shouldRejectRemovingInvitedMembership() {
        WorkspaceMembership invited =
                WorkspaceMembership.invited(workspace, targetUser);
        ReflectionTestUtils.setField(invited, "id", MEMBERSHIP_ID);
        stubLockedTarget(invited);

        assertThrows(InvalidWorkspaceMembershipOperationException.class, () ->
                service.removeMember(WORKSPACE_ID, ACTOR_ID, TARGET_ID));

        assertEquals(MembershipStatus.INVITED, invited.getStatus());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectManagingMissingTarget() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, TARGET_ID))
                .thenReturn(Optional.empty());

        assertThrows(WorkspaceMemberNotFoundException.class, () ->
                service.removeMember(WORKSPACE_ID, ACTOR_ID, TARGET_ID));

        verify(authorizationService).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, MEMBERS_MANAGE);
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldReactivateSuspendedMemberAndAudit() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        target.suspend();
        stubLockedTarget(target);

        WorkspaceMembershipResponse response = service.reactivateMember(
                WORKSPACE_ID, ACTOR_ID, TARGET_ID);

        assertEquals("ACTIVE", response.status());
        assertEquals(MembershipStatus.ACTIVE, target.getStatus());
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                "WORKSPACE_MEMBER_REACTIVATED",
                MEMBERSHIP_RESOURCE,
                MEMBERSHIP_ID.toString(),
                Map.of("targetUserId", TARGET_ID.toString())
        );
        verify(membershipRepository, never())
                .countEffectiveActiveOwnersByWorkspaceId(any());
    }

    @Test
    void shouldRejectReactivatingActiveMember() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);

        assertThrows(InvalidWorkspaceMembershipOperationException.class, () ->
                service.reactivateMember(WORKSPACE_ID, ACTOR_ID, TARGET_ID));

        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectNonOwnerReactivatingAdminTarget() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(adminRole));
        target.suspend();
        stubLockedTarget(target);
        doNothing().when(authorizationService)
                .requirePermissionForUpdate(
                        ACTOR_ID, WORKSPACE_ID, MEMBERS_MANAGE);
        doThrow(new WorkspaceAccessDeniedException())
                .when(authorizationService)
                .requirePermissionForUpdate(
                        ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                service.reactivateMember(WORKSPACE_ID, ACTOR_ID, TARGET_ID));

        assertEquals(MembershipStatus.SUSPENDED, target.getStatus());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldLetMemberLeaveWithoutManagePermission() {
        WorkspaceMembership self =
                activeMembership(actorUser, Set.of(memberRole));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, ACTOR_ID))
                .thenReturn(Optional.of(self));
        stubCounts(1L, 1L);

        WorkspaceMembershipResponse response = service.removeMember(
                WORKSPACE_ID, ACTOR_ID, ACTOR_ID);

        assertEquals("REMOVED", response.status());
        assertEquals(MembershipStatus.REMOVED, self.getStatus());
        verifyNoInteractions(authorizationService);
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                "WORKSPACE_MEMBER_LEFT",
                MEMBERSHIP_RESOURCE,
                MEMBERSHIP_ID.toString(),
                Map.of("targetUserId", ACTOR_ID.toString())
        );
    }

    @Test
    void shouldRejectSelfLeaveWhenWorkspaceIsSuspended() {
        Workspace suspendedWorkspace = mock(Workspace.class);
        when(suspendedWorkspace.getStatus())
                .thenReturn(WorkspaceStatus.SUSPENDED);
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(suspendedWorkspace));

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                service.removeMember(WORKSPACE_ID, ACTOR_ID, ACTOR_ID));

        verifyNoInteractions(
                membershipRepository,
                authorizationService,
                auditLogService
        );
    }

    @Test
    void shouldRejectSelfLeaveWhenOwnMembershipIsNotActive() {
        WorkspaceMembership self =
                activeMembership(actorUser, Set.of(memberRole));
        self.suspend();
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, ACTOR_ID))
                .thenReturn(Optional.of(self));

        assertThrows(InvalidWorkspaceMembershipOperationException.class, () ->
                service.removeMember(WORKSPACE_ID, ACTOR_ID, ACTOR_ID));

        assertEquals(MembershipStatus.SUSPENDED, self.getStatus());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectSelfLeaveWhenNoMembershipExists() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, ACTOR_ID))
                .thenReturn(Optional.empty());

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                service.removeMember(WORKSPACE_ID, ACTOR_ID, ACTOR_ID));

        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectLastOwnerLeavingWorkspace() {
        WorkspaceMembership self =
                activeMembership(actorUser, Set.of(ownerRole));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, ACTOR_ID))
                .thenReturn(Optional.of(self));
        stubCounts(1L, 0L);

        assertThrows(LastWorkspaceOwnerProtectionException.class, () ->
                service.removeMember(WORKSPACE_ID, ACTOR_ID, ACTOR_ID));

        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectSelfSuspend() {
        WorkspaceMembership self =
                activeMembership(actorUser, Set.of(adminRole));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, ACTOR_ID))
                .thenReturn(Optional.of(self));

        assertThrows(InvalidWorkspaceMembershipOperationException.class, () ->
                service.suspendMember(WORKSPACE_ID, ACTOR_ID, ACTOR_ID));

        assertEquals(MembershipStatus.ACTIVE, self.getStatus());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldUpdateRolesAndAuditBeforeAndAfter() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);
        stubCounts(1L, 1L);
        when(roleRepository.findByCode("ADMIN"))
                .thenReturn(Optional.of(adminRole));
        when(roleRepository.findByCode("MEMBER"))
                .thenReturn(Optional.of(memberRole));

        WorkspaceMembershipResponse response = service.updateRoles(
                WORKSPACE_ID,
                ACTOR_ID,
                TARGET_ID,
                List.of("ADMIN", "MEMBER")
        );

        assertEquals(Set.of(adminRole, memberRole), target.getRoles());
        assertEquals("ACTIVE", response.status());
        assertEquals(2, response.roles().size());
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                "WORKSPACE_MEMBER_ROLES_UPDATED",
                MEMBERSHIP_RESOURCE,
                MEMBERSHIP_ID.toString(),
                Map.of(
                        "targetUserId", TARGET_ID.toString(),
                        "rolesBefore", List.of("MEMBER"),
                        "rolesAfter", List.of("ADMIN", "MEMBER")
                )
        );
    }

    @Test
    void shouldTreatIdenticalRoleSetAsNoOpWithoutAudit() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);

        WorkspaceMembershipResponse response = service.updateRoles(
                WORKSPACE_ID, ACTOR_ID, TARGET_ID, List.of("MEMBER"));

        assertEquals("ACTIVE", response.status());
        assertEquals(Set.of(memberRole), target.getRoles());
        verifyNoInteractions(auditLogService, roleRepository);
        verify(membershipRepository, never())
                .countEffectiveActiveOwnersByWorkspaceId(any());
        verify(membershipRepository, never()).flush();
    }

    @Test
    void shouldAllowSelfDemotionFromOwnerWhenAnotherEffectiveOwnerRemains() {
        WorkspaceMembership self =
                activeMembership(actorUser, Set.of(ownerRole));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, ACTOR_ID))
                .thenReturn(Optional.of(self));
        stubCounts(2L, 1L);
        when(roleRepository.findByCode("MEMBER"))
                .thenReturn(Optional.of(memberRole));

        WorkspaceMembershipResponse response = service.updateRoles(
                WORKSPACE_ID, ACTOR_ID, ACTOR_ID, List.of("MEMBER"));

        assertEquals(Set.of(memberRole), self.getRoles());
        assertEquals("ACTIVE", response.status());
        verify(authorizationService).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, ROLES_MANAGE);
        verify(authorizationService).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                "WORKSPACE_MEMBER_ROLES_UPDATED",
                MEMBERSHIP_RESOURCE,
                MEMBERSHIP_ID.toString(),
                Map.of(
                        "targetUserId", ACTOR_ID.toString(),
                        "rolesBefore", List.of("OWNER"),
                        "rolesAfter", List.of("MEMBER")
                )
        );
    }

    @Test
    void shouldRejectRemovingTheLastEffectiveOwnerRole() {
        WorkspaceMembership self =
                activeMembership(actorUser, Set.of(ownerRole));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, ACTOR_ID))
                .thenReturn(Optional.of(self));
        stubCounts(1L, 0L);
        when(roleRepository.findByCode("MEMBER"))
                .thenReturn(Optional.of(memberRole));

        assertThrows(LastWorkspaceOwnerProtectionException.class, () ->
                service.updateRoles(
                        WORKSPACE_ID, ACTOR_ID, ACTOR_ID, List.of("MEMBER")));

        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectNonOwnerGrantingOwnerRole() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);
        doNothing().when(authorizationService)
                .requirePermissionForUpdate(
                        ACTOR_ID, WORKSPACE_ID, ROLES_MANAGE);
        doThrow(new WorkspaceAccessDeniedException())
                .when(authorizationService)
                .requirePermissionForUpdate(
                        ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                service.updateRoles(
                        WORKSPACE_ID,
                        ACTOR_ID,
                        TARGET_ID,
                        List.of("OWNER", "MEMBER")
                ));

        assertEquals(Set.of(memberRole), target.getRoles());
        verifyNoInteractions(auditLogService, roleRepository);
    }

    @Test
    void shouldRejectSelfEscalationToOwnerWithoutTransferPermission() {
        WorkspaceMembership self =
                activeMembership(actorUser, Set.of(adminRole));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, ACTOR_ID))
                .thenReturn(Optional.of(self));
        doNothing().when(authorizationService)
                .requirePermissionForUpdate(
                        ACTOR_ID, WORKSPACE_ID, ROLES_MANAGE);
        doThrow(new WorkspaceAccessDeniedException())
                .when(authorizationService)
                .requirePermissionForUpdate(
                        ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                service.updateRoles(
                        WORKSPACE_ID,
                        ACTOR_ID,
                        ACTOR_ID,
                        List.of("OWNER", "ADMIN")
                ));

        assertEquals(Set.of(adminRole), self.getRoles());
        verifyNoInteractions(auditLogService, roleRepository);
    }

    @Test
    void shouldRejectUnknownRoleCodeBeforeLocking() {
        assertThrows(InvalidWorkspaceRoleException.class, () ->
                service.updateRoles(
                        WORKSPACE_ID, ACTOR_ID, TARGET_ID, List.of("UNKNOWN")));

        verifyNoInteractions(
                workspaceRepository,
                membershipRepository,
                authorizationService,
                auditLogService,
                roleRepository
        );
    }

    @Test
    void shouldRejectEmptyRoleCodesAtServiceLevel() {
        assertThrows(MemberRolesRequiredException.class, () ->
                service.updateRoles(
                        WORKSPACE_ID, ACTOR_ID, TARGET_ID, List.of()));

        verifyNoInteractions(
                workspaceRepository,
                membershipRepository,
                authorizationService,
                auditLogService,
                roleRepository
        );
    }

    @Test
    void shouldRejectRoleChangesOnSuspendedMember() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        target.suspend();
        stubLockedTarget(target);

        assertThrows(InvalidWorkspaceMembershipOperationException.class, () ->
                service.updateRoles(
                        WORKSPACE_ID, ACTOR_ID, TARGET_ID, List.of("MEMBER")));

        assertEquals(Set.of(memberRole), target.getRoles());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectNonOwnerGrantingAdminRole() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);
        doNothing().when(authorizationService)
                .requirePermissionForUpdate(
                        ACTOR_ID, WORKSPACE_ID, ROLES_MANAGE);
        doThrow(new WorkspaceAccessDeniedException())
                .when(authorizationService)
                .requirePermissionForUpdate(
                        ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                service.updateRoles(
                        WORKSPACE_ID,
                        ACTOR_ID,
                        TARGET_ID,
                        List.of("ADMIN", "MEMBER")
                ));

        assertEquals(Set.of(memberRole), target.getRoles());
        verifyNoInteractions(auditLogService, roleRepository);
    }

    @Test
    void shouldAllowOwnerGrantingAdminRole() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);
        stubCounts(1L, 1L);
        when(roleRepository.findByCode("ADMIN"))
                .thenReturn(Optional.of(adminRole));
        when(roleRepository.findByCode("MEMBER"))
                .thenReturn(Optional.of(memberRole));

        WorkspaceMembershipResponse response = service.updateRoles(
                WORKSPACE_ID,
                ACTOR_ID,
                TARGET_ID,
                List.of("ADMIN", "MEMBER")
        );

        assertEquals(Set.of(adminRole, memberRole), target.getRoles());
        assertEquals(2, response.roles().size());
        verify(authorizationService).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                "WORKSPACE_MEMBER_ROLES_UPDATED",
                MEMBERSHIP_RESOURCE,
                MEMBERSHIP_ID.toString(),
                Map.of(
                        "targetUserId", TARGET_ID.toString(),
                        "rolesBefore", List.of("MEMBER"),
                        "rolesAfter", List.of("ADMIN", "MEMBER")
                )
        );
    }

    @Test
    void shouldRejectNonOwnerRemovingAdminOrOwnerTarget() {
        for (Role privilegedRole : List.of(adminRole, ownerRole)) {
            WorkspaceMembership target =
                    activeMembership(targetUser, Set.of(privilegedRole));
            when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                    .thenReturn(Optional.of(workspace));
            when(membershipRepository
                    .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, TARGET_ID))
                    .thenReturn(Optional.of(target));
            doNothing().when(authorizationService)
                    .requirePermissionForUpdate(
                            ACTOR_ID, WORKSPACE_ID, MEMBERS_MANAGE);
            doThrow(new WorkspaceAccessDeniedException())
                    .when(authorizationService)
                    .requirePermissionForUpdate(
                            ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);

            assertThrows(WorkspaceAccessDeniedException.class, () ->
                    service.removeMember(WORKSPACE_ID, ACTOR_ID, TARGET_ID));

            assertEquals(MembershipStatus.ACTIVE, target.getStatus());
            assertEquals(Set.of(privilegedRole), target.getRoles());
        }

        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectNonOwnerUpdatingRolesOfAdminOrOwnerTarget() {
        for (Role privilegedRole : List.of(adminRole, ownerRole)) {
            WorkspaceMembership target =
                    activeMembership(targetUser, Set.of(privilegedRole));
            when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                    .thenReturn(Optional.of(workspace));
            when(membershipRepository
                    .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, TARGET_ID))
                    .thenReturn(Optional.of(target));
            doNothing().when(authorizationService)
                    .requirePermissionForUpdate(
                            ACTOR_ID, WORKSPACE_ID, ROLES_MANAGE);
            doThrow(new WorkspaceAccessDeniedException())
                    .when(authorizationService)
                    .requirePermissionForUpdate(
                            ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);

            assertThrows(WorkspaceAccessDeniedException.class, () ->
                    service.updateRoles(
                            WORKSPACE_ID,
                            ACTOR_ID,
                            TARGET_ID,
                            List.of("MEMBER")
                    ));

            assertEquals(Set.of(privilegedRole), target.getRoles());
        }

        verifyNoInteractions(auditLogService, roleRepository);
    }

    @Test
    void shouldDeduplicateRequestedRoleCodes() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(memberRole));
        stubLockedTarget(target);
        stubCounts(1L, 1L);
        when(roleRepository.findByCode("ADMIN"))
                .thenReturn(Optional.of(adminRole));

        WorkspaceMembershipResponse response = service.updateRoles(
                WORKSPACE_ID,
                ACTOR_ID,
                TARGET_ID,
                List.of("ADMIN", "ADMIN")
        );

        assertEquals(Set.of(adminRole), target.getRoles());
        assertEquals(1, response.roles().size());
        verify(roleRepository, times(1)).findByCode("ADMIN");
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                "WORKSPACE_MEMBER_ROLES_UPDATED",
                MEMBERSHIP_RESOURCE,
                MEMBERSHIP_ID.toString(),
                Map.of(
                        "targetUserId", TARGET_ID.toString(),
                        "rolesBefore", List.of("MEMBER"),
                        "rolesAfter", List.of("ADMIN")
                )
        );
    }

    @Test
    void shouldRejectNullRoleCodeElement() {
        List<String> roleCodes = Arrays.asList("MEMBER", null);

        assertThrows(InvalidWorkspaceRoleException.class, () ->
                service.updateRoles(
                        WORKSPACE_ID, ACTOR_ID, TARGET_ID, roleCodes));

        verifyNoInteractions(
                workspaceRepository,
                membershipRepository,
                authorizationService,
                auditLogService,
                roleRepository
        );
    }

    @Test
    void shouldTreatNoOpRoleSetAsNoOpBeforeTransferGate() {
        WorkspaceMembership target =
                activeMembership(targetUser, Set.of(adminRole));
        stubLockedTarget(target);

        WorkspaceMembershipResponse response = service.updateRoles(
                WORKSPACE_ID, ACTOR_ID, TARGET_ID, List.of("ADMIN"));

        assertEquals("ACTIVE", response.status());
        assertEquals(Set.of(adminRole), target.getRoles());
        verify(authorizationService, never()).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, TRANSFER_OWNERSHIP);
        verifyNoInteractions(auditLogService, roleRepository);
        verify(membershipRepository, never()).flush();
    }

    private UserAccount newUser(UUID id) {
        UserAccount user = mock(UserAccount.class);
        lenient().when(user.getId()).thenReturn(id);
        lenient().when(user.getEmail())
                .thenReturn("user-" + id + "@example.test");
        lenient().when(user.getDisplayName()).thenReturn("Test User");
        return user;
    }

    private Role newRole(String code, String name) {
        Role role = mock(Role.class);
        lenient().when(role.getCode()).thenReturn(code);
        lenient().when(role.getName()).thenReturn(name);
        return role;
    }

    private WorkspaceMembership activeMembership(
            UserAccount user,
            Set<Role> roles
    ) {
        WorkspaceMembership membership =
                new WorkspaceMembership(workspace, user);
        for (Role role : roles) {
            membership.assignRole(role);
        }
        ReflectionTestUtils.setField(membership, "id", MEMBERSHIP_ID);
        return membership;
    }

    private void stubLockedTarget(WorkspaceMembership target) {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(membershipRepository
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, TARGET_ID))
                .thenReturn(Optional.of(target));
    }

    private void stubCounts(long ownersBefore, long ownersAfter) {
        when(membershipRepository
                .countEffectiveActiveOwnersByWorkspaceId(WORKSPACE_ID))
                .thenReturn(ownersBefore, ownersAfter);
    }
}
