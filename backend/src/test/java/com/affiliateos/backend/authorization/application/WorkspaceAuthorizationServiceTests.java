package com.affiliateos.backend.authorization.application;

import com.affiliateos.backend.authorization.domain.Permission;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.WorkspaceAuthorizationRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkspaceAuthorizationServiceTests {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID WORKSPACE_ID = UUID.randomUUID();
    private static final String PERMISSION_CODE = "workspace:read";

    @Mock
    private WorkspaceAuthorizationRepository authorizationRepository;

    private WorkspaceAuthorizationService service;

    @BeforeEach
    void setUp() {
        service = new WorkspaceAuthorizationService(authorizationRepository);
    }

    @Test
    void shouldAllowWhenRepositoryConfirmsPermission() {
        when(authorizationRepository.existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        )).thenReturn(true);

        assertDoesNotThrow(() ->
                service.requirePermission(USER_ID, WORKSPACE_ID, PERMISSION_CODE)
        );

        verify(authorizationRepository).existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        );
    }

    @Test
    void shouldDenyWhenRepositoryFindsNoMatchingPermission() {
        when(authorizationRepository.existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        )).thenReturn(false);

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );
    }

    @Test
    void shouldDenyWhenUserIdIsNull() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        null, WORKSPACE_ID, PERMISSION_CODE
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void shouldDenyWhenWorkspaceIdIsNull() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        USER_ID, null, PERMISSION_CODE
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void shouldDenyWhenPermissionCodeIsNull() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        USER_ID, WORKSPACE_ID, null
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void shouldDenyWhenPermissionCodeIsBlank() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermission(
                        USER_ID, WORKSPACE_ID, "   "
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void shouldPropagateRepositoryFailureWithoutGrantingAccess() {
        when(authorizationRepository.existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        )).thenThrow(new IllegalStateException("Database unavailable"));

        assertThrows(
                IllegalStateException.class,
                () -> service.requirePermission(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );
    }

    @Test
    void shouldAllowForUpdateWhenLockedMembershipHasPermission() {
        WorkspaceMembership membership = lockedMembership(
                MembershipStatus.ACTIVE,
                WorkspaceStatus.ACTIVE,
                true,
                PERMISSION_CODE
        );

        when(authorizationRepository.findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        )).thenReturn(Optional.of(membership));

        assertDoesNotThrow(() -> service.requirePermissionForUpdate(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        ));

        verify(authorizationRepository).findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        );
        verify(authorizationRepository, never())
                .existsActiveMembershipWithPermission(any(), any(), anyString());
    }

    @Test
    void shouldAllowForUpdateWhenAnyAssignedRoleGrantsPermission() {
        WorkspaceMembership membership = lockedMembership(
                MembershipStatus.ACTIVE,
                WorkspaceStatus.ACTIVE,
                true,
                "members:read",
                PERMISSION_CODE
        );

        when(authorizationRepository.findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        )).thenReturn(Optional.of(membership));

        assertDoesNotThrow(() -> service.requirePermissionForUpdate(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        ));
    }

    @Test
    void shouldDenyForUpdateWhenLockedMembershipDoesNotExist() {
        when(authorizationRepository.findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        )).thenReturn(Optional.empty());

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermissionForUpdate(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );

        verify(authorizationRepository).findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        );
    }

    @Test
    void shouldDenyForUpdateWhenMembershipIsNotActive() {
        WorkspaceMembership membership = lockedMembership(
                MembershipStatus.SUSPENDED,
                WorkspaceStatus.ACTIVE,
                true,
                PERMISSION_CODE
        );

        when(authorizationRepository.findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        )).thenReturn(Optional.of(membership));

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermissionForUpdate(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );
    }

    @Test
    void shouldDenyForUpdateWhenWorkspaceIsNotActive() {
        WorkspaceMembership membership = lockedMembership(
                MembershipStatus.ACTIVE,
                WorkspaceStatus.SUSPENDED,
                true,
                PERMISSION_CODE
        );

        when(authorizationRepository.findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        )).thenReturn(Optional.of(membership));

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermissionForUpdate(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );
    }

    @Test
    void shouldDenyForUpdateWhenActorUserIsNotActive() {
        WorkspaceMembership membership = lockedMembership(
                MembershipStatus.ACTIVE,
                WorkspaceStatus.ACTIVE,
                false,
                PERMISSION_CODE
        );

        when(authorizationRepository.findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        )).thenReturn(Optional.of(membership));

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermissionForUpdate(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );
    }

    @Test
    void shouldDenyForUpdateWhenPermissionIsNotGranted() {
        WorkspaceMembership membership = lockedMembership(
                MembershipStatus.ACTIVE,
                WorkspaceStatus.ACTIVE,
                true,
                "members:read"
        );

        when(authorizationRepository.findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        )).thenReturn(Optional.of(membership));

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermissionForUpdate(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );
    }

    @Test
    void shouldDenyForUpdateWhenArgumentsAreInvalid() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermissionForUpdate(
                        null, WORKSPACE_ID, PERMISSION_CODE
                )
        );
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermissionForUpdate(
                        USER_ID, null, PERMISSION_CODE
                )
        );
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermissionForUpdate(
                        USER_ID, WORKSPACE_ID, null
                )
        );
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.requirePermissionForUpdate(
                        USER_ID, WORKSPACE_ID, "   "
                )
        );

        verifyNoInteractions(authorizationRepository);
    }

    @Test
    void shouldPropagateRepositoryFailureForUpdate() {
        when(authorizationRepository.findMembershipForUpdate(
                WORKSPACE_ID, USER_ID
        )).thenThrow(new IllegalStateException("Database unavailable"));

        assertThrows(
                IllegalStateException.class,
                () -> service.requirePermissionForUpdate(
                        USER_ID, WORKSPACE_ID, PERMISSION_CODE
                )
        );
    }

    @Test
    void shouldReportPermissionFromReadOnlyProbe() {
        when(authorizationRepository.existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        )).thenReturn(true);

        assertTrue(service.hasPermission(USER_ID, WORKSPACE_ID, PERMISSION_CODE));

        verify(authorizationRepository).existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        );
    }

    @Test
    void shouldReportMissingPermissionFromReadOnlyProbe() {
        when(authorizationRepository.existsActiveMembershipWithPermission(
                USER_ID, WORKSPACE_ID, PERMISSION_CODE
        )).thenReturn(false);

        assertFalse(service.hasPermission(USER_ID, WORKSPACE_ID, PERMISSION_CODE));
    }

    @Test
    void shouldRejectInvalidArgumentsForReadOnlyProbe() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.hasPermission(null, WORKSPACE_ID, PERMISSION_CODE)
        );
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.hasPermission(USER_ID, null, PERMISSION_CODE)
        );
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.hasPermission(USER_ID, WORKSPACE_ID, "  ")
        );

        verifyNoInteractions(authorizationRepository);
    }

    private WorkspaceMembership lockedMembership(
            MembershipStatus membershipStatus,
            WorkspaceStatus workspaceStatus,
            boolean userActive,
            String... permissionCodes
    ) {
        WorkspaceMembership membership = mock(WorkspaceMembership.class);
        Workspace workspace = mock(Workspace.class);
        UserAccount user = mock(UserAccount.class);

        lenient().when(membership.getStatus()).thenReturn(membershipStatus);
        lenient().when(membership.getWorkspace()).thenReturn(workspace);
        lenient().when(workspace.getStatus()).thenReturn(workspaceStatus);
        lenient().when(membership.getUser()).thenReturn(user);
        lenient().when(user.isActive()).thenReturn(userActive);

        Set<Role> roles = new HashSet<>();
        for (String permissionCode : permissionCodes) {
            Role role = mock(Role.class);
            Permission permission = mock(Permission.class);
            lenient().when(permission.getCode()).thenReturn(permissionCode);
            lenient().when(role.getPermissions()).thenReturn(Set.of(permission));
            roles.add(role);
        }
        lenient().when(membership.getRoles()).thenReturn(roles);

        return membership;
    }
}
