package com.affiliateos.backend.workspace.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkspaceCreationServiceTests {

    private static final UUID USER_ID = UUID.randomUUID();

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private WorkspaceMembershipRepository membershipRepository;

    @Mock
    private UserAccountRepository userAccountRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private Role ownerRole;

    private WorkspaceCreationService service;
    private UserAccount activeUser;

    @BeforeEach
    void setUp() {
        service = new WorkspaceCreationService(
                workspaceRepository,
                membershipRepository,
                userAccountRepository,
                roleRepository
        );

        activeUser = new UserAccount(
                "owner@example.com",
                "Workspace Owner",
                "test-password-hash"
        );
        activeUser.markEmailVerified();
    }

    @Test
    void shouldCreateWorkspaceAndAssignOwnerMembership() {
        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(activeUser));
        when(roleRepository.findByCode("OWNER"))
                .thenReturn(Optional.of(ownerRole));
        when(workspaceRepository.existsBySlug(anyString()))
                .thenReturn(false);
        when(workspaceRepository.save(any(Workspace.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Workspace result = service.createWorkspace(USER_ID, "My Workspace");

        assertNotNull(result);
        assertEquals("My Workspace", result.getName());
        assertTrue(result.getSlug().matches(
                "^my-workspace-[a-f0-9]{8}$"
        ));

        ArgumentCaptor<WorkspaceMembership> membershipCaptor =
                ArgumentCaptor.forClass(WorkspaceMembership.class);

        verify(userAccountRepository).findByIdForUpdate(USER_ID);
        verify(roleRepository).findByCode("OWNER");
        verify(workspaceRepository).save(result);
        verify(membershipRepository).save(membershipCaptor.capture());

        WorkspaceMembership membership = membershipCaptor.getValue();
        assertSame(result, membership.getWorkspace());
        assertSame(activeUser, membership.getUser());
        assertTrue(membership.getRoles().contains(ownerRole));
    }

    @Test
    void shouldRejectNullUserId() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.createWorkspace(null, "My Workspace")
        );

        verifyNoInteractions(
                userAccountRepository,
                roleRepository,
                workspaceRepository,
                membershipRepository
        );
    }

    @Test
    void shouldRejectMissingUser() {
        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.createWorkspace(USER_ID, "My Workspace")
        );

        verifyNoInteractions(
                roleRepository,
                workspaceRepository,
                membershipRepository
        );
    }

    @Test
    void shouldRejectInactiveUser() {
        UserAccount inactiveUser = new UserAccount(
                "inactive@example.com",
                "Inactive User",
                "test-password-hash"
        );

        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(inactiveUser));

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> service.createWorkspace(USER_ID, "My Workspace")
        );

        verifyNoInteractions(
                roleRepository,
                workspaceRepository,
                membershipRepository
        );
    }

    @Test
    void shouldRejectBlankWorkspaceName() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.createWorkspace(USER_ID, "   ")
        );

        verifyNoInteractions(
                userAccountRepository,
                roleRepository,
                workspaceRepository,
                membershipRepository
        );
    }

    @Test
    void shouldRejectWorkspaceNameLongerThan120Characters() {
        String longName = "a".repeat(121);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.createWorkspace(USER_ID, longName)
        );

        verifyNoInteractions(
                userAccountRepository,
                roleRepository,
                workspaceRepository,
                membershipRepository
        );
    }

    @Test
    void shouldFailWhenOwnerRoleIsMissing() {
        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(activeUser));
        when(roleRepository.findByCode("OWNER"))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalStateException.class,
                () -> service.createWorkspace(USER_ID, "My Workspace")
        );

        verifyNoInteractions(workspaceRepository, membershipRepository);
    }

    @Test
    void shouldFailWhenSlugCannotBeGenerated() {
        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(activeUser));
        when(roleRepository.findByCode("OWNER"))
                .thenReturn(Optional.of(ownerRole));
        when(workspaceRepository.existsBySlug(anyString()))
                .thenReturn(true);

        assertThrows(
                IllegalStateException.class,
                () -> service.createWorkspace(USER_ID, "My Workspace")
        );

        verify(workspaceRepository, times(10)).existsBySlug(anyString());
        verify(workspaceRepository, never()).save(any(Workspace.class));
        verifyNoInteractions(membershipRepository);
    }
}
