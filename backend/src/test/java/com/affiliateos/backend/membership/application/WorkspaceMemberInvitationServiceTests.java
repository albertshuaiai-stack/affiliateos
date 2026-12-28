package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitation;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitationStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMemberInvitationRepository;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMemberInvitationCreatedResponse;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkspaceMemberInvitationServiceTests {

    private static final UUID WORKSPACE_ID = UUID.randomUUID();
    private static final UUID INVITER_ID = UUID.randomUUID();
    private static final UUID INVITED_USER_ID = UUID.randomUUID();
    private static final String INVITED_EMAIL = "invitee@example.com";
    private static final String RAW_TOKEN = "raw-token-value";
    private static final String TOKEN_HASH = "a".repeat(64);
    private static final String INVITED_ACTION = "WORKSPACE_MEMBER_INVITED";
    private static final String INVITATION_RESOURCE = "WORKSPACE_MEMBER_INVITATION";

    @Mock
    private WorkspaceRepository workspaceRepository;
    @Mock
    private UserAccountRepository userAccountRepository;
    @Mock
    private WorkspaceMembershipRepository membershipRepository;
    @Mock
    private WorkspaceMemberInvitationRepository invitationRepository;
    @Mock
    private InvitationTokenGenerator tokenGenerator;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private WorkspaceAuthorizationService authorizationService;

    private Workspace activeWorkspace;
    private UserAccount activeInvitedUser;
    private UserAccount inviter;
    private WorkspaceMemberInvitationService service;

    @BeforeEach
    void setUp() {
        activeWorkspace = mock(Workspace.class);
        lenient().when(activeWorkspace.getStatus()).thenReturn(WorkspaceStatus.ACTIVE);

        activeInvitedUser = mock(UserAccount.class);
        lenient().when(activeInvitedUser.getId()).thenReturn(INVITED_USER_ID);
        lenient().when(activeInvitedUser.isActive()).thenReturn(true);

        inviter = mock(UserAccount.class);

        service = new WorkspaceMemberInvitationService(
                workspaceRepository,
                userAccountRepository,
                membershipRepository,
                invitationRepository,
                tokenGenerator,
                auditLogService,
                authorizationService
        );
    }

    private void stubHappyPath() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(activeWorkspace));
        when(userAccountRepository.findByEmailForUpdate(INVITED_EMAIL))
                .thenReturn(Optional.of(activeInvitedUser));
        when(invitationRepository.findByWorkspaceAndUserAndStatusForUpdate(
                eq(WORKSPACE_ID), eq(INVITED_USER_ID), eq(WorkspaceMemberInvitationStatus.PENDING)))
                .thenReturn(Optional.empty());
        when(tokenGenerator.generateToken()).thenReturn(RAW_TOKEN);
        when(tokenGenerator.hashToken(RAW_TOKEN)).thenReturn(TOKEN_HASH);
        when(userAccountRepository.getReferenceById(INVITER_ID)).thenReturn(inviter);
        when(invitationRepository.save(any(WorkspaceMemberInvitation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void shouldCreateInvitationForNewUserAndAudit() {
        stubHappyPath();
        when(membershipRepository.findByWorkspaceAndUserForUpdate(eq(WORKSPACE_ID), any()))
                .thenReturn(Optional.empty());

        WorkspaceMemberInvitationCreatedResponse response = service.createInvitation(
                WORKSPACE_ID, INVITED_EMAIL, INVITER_ID);

        verify(authorizationService).requirePermission(INVITER_ID, WORKSPACE_ID, "members:invite");
        assertEquals(RAW_TOKEN, response.token());
        Instant now = Instant.now();
        assertTrue(response.expiresAt().isAfter(now.plus(Duration.ofDays(6))));
        assertTrue(response.expiresAt().isBefore(now.plus(Duration.ofDays(8))));

        ArgumentCaptor<WorkspaceMembership> membershipCaptor =
                ArgumentCaptor.forClass(WorkspaceMembership.class);
        verify(membershipRepository).save(membershipCaptor.capture());
        assertEquals(MembershipStatus.INVITED, membershipCaptor.getValue().getStatus());
        assertSame(activeWorkspace, membershipCaptor.getValue().getWorkspace());
        assertSame(activeInvitedUser, membershipCaptor.getValue().getUser());

        ArgumentCaptor<WorkspaceMemberInvitation> invitationCaptor =
                ArgumentCaptor.forClass(WorkspaceMemberInvitation.class);
        verify(invitationRepository).save(invitationCaptor.capture());
        WorkspaceMemberInvitation invitation = invitationCaptor.getValue();
        assertEquals(TOKEN_HASH, invitation.getTokenHash());
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, invitation.getStatus());
        assertSame(activeWorkspace, invitation.getWorkspace());
        assertSame(activeInvitedUser, invitation.getInvitedUser());
        assertSame(inviter, invitation.getInvitedBy());
        assertEquals(response.expiresAt(), invitation.getExpiresAt());

        verify(auditLogService).recordSuccess(
                eq(INVITER_ID),
                eq(WORKSPACE_ID),
                eq(INVITED_ACTION),
                eq(INVITATION_RESOURCE),
                anyString(),
                eq(Map.of("invitedUserId", INVITED_USER_ID.toString()))
        );
    }

    @Test
    void shouldNormalizeEmailBeforeLookup() {
        stubHappyPath();
        when(membershipRepository.findByWorkspaceAndUserForUpdate(eq(WORKSPACE_ID), any()))
                .thenReturn(Optional.empty());

        service.createInvitation(WORKSPACE_ID, "  Invitee@Example.COM  ", INVITER_ID);

        verify(userAccountRepository).findByEmailForUpdate(INVITED_EMAIL);
    }

    @Test
    void shouldRejectBlankEmail() {
        assertThrows(IllegalArgumentException.class,
                () -> service.createInvitation(WORKSPACE_ID, "   ", INVITER_ID));

        verifyNoInteractions(workspaceRepository, userAccountRepository,
                membershipRepository, invitationRepository, tokenGenerator, auditLogService);
    }

    @Test
    void shouldRejectWhenPermissionDenied() {
        doThrow(new WorkspaceAccessDeniedException())
                .when(authorizationService)
                .requirePermission(INVITER_ID, WORKSPACE_ID, "members:invite");

        assertThrows(WorkspaceAccessDeniedException.class,
                () -> service.createInvitation(WORKSPACE_ID, INVITED_EMAIL, INVITER_ID));

        verifyNoInteractions(workspaceRepository, userAccountRepository,
                membershipRepository, invitationRepository, tokenGenerator, auditLogService);
    }

    @Test
    void shouldRejectUsablePendingInvitation() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation existing = new WorkspaceMemberInvitation(
                activeWorkspace, activeInvitedUser, inviter, TOKEN_HASH,
                now.minus(Duration.ofHours(1)), now.plus(Duration.ofDays(6)));

        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(activeWorkspace));
        when(userAccountRepository.findByEmailForUpdate(INVITED_EMAIL))
                .thenReturn(Optional.of(activeInvitedUser));
        when(membershipRepository.findByWorkspaceAndUserForUpdate(eq(WORKSPACE_ID), any()))
                .thenReturn(Optional.of(WorkspaceMembership.invited(activeWorkspace, activeInvitedUser)));
        when(invitationRepository.findByWorkspaceAndUserAndStatusForUpdate(
                eq(WORKSPACE_ID), eq(INVITED_USER_ID), eq(WorkspaceMemberInvitationStatus.PENDING)))
                .thenReturn(Optional.of(existing));

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.createInvitation(WORKSPACE_ID, INVITED_EMAIL, INVITER_ID));
        assertEquals("A pending invitation already exists.", exception.getMessage());
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, existing.getStatus());
        verifyNoInteractions(tokenGenerator);
        verify(invitationRepository, never()).save(any());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRevokeExpiredPendingInvitationAndCreateNewOne() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation expired = new WorkspaceMemberInvitation(
                activeWorkspace, activeInvitedUser, inviter, TOKEN_HASH,
                now.minus(Duration.ofDays(8)), now.minus(Duration.ofDays(1)));

        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(activeWorkspace));
        when(userAccountRepository.findByEmailForUpdate(INVITED_EMAIL))
                .thenReturn(Optional.of(activeInvitedUser));
        when(tokenGenerator.generateToken()).thenReturn(RAW_TOKEN);
        when(tokenGenerator.hashToken(RAW_TOKEN)).thenReturn(TOKEN_HASH);
        when(userAccountRepository.getReferenceById(INVITER_ID)).thenReturn(inviter);
        when(invitationRepository.save(any(WorkspaceMemberInvitation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(membershipRepository.findByWorkspaceAndUserForUpdate(eq(WORKSPACE_ID), any()))
                .thenReturn(Optional.of(WorkspaceMembership.invited(activeWorkspace, activeInvitedUser)));
        when(invitationRepository.findByWorkspaceAndUserAndStatusForUpdate(
                eq(WORKSPACE_ID), eq(INVITED_USER_ID), eq(WorkspaceMemberInvitationStatus.PENDING)))
                .thenReturn(Optional.of(expired));

        WorkspaceMemberInvitationCreatedResponse response =
                service.createInvitation(WORKSPACE_ID, INVITED_EMAIL, INVITER_ID);

        assertEquals(WorkspaceMemberInvitationStatus.REVOKED, expired.getStatus());
        assertNotNull(expired.getRevokedAt());
        assertEquals(RAW_TOKEN, response.token());
        verify(invitationRepository).save(any(WorkspaceMemberInvitation.class));
        verify(auditLogService).recordSuccess(
                eq(INVITER_ID), eq(WORKSPACE_ID), eq(INVITED_ACTION),
                eq(INVITATION_RESOURCE), anyString(),
                eq(Map.of("invitedUserId", INVITED_USER_ID.toString())));
    }

    @Test
    void shouldReinviteRemovedMembership() {
        WorkspaceMembership removed = new WorkspaceMembership(activeWorkspace, activeInvitedUser);
        removed.remove();
        assertEquals(MembershipStatus.REMOVED, removed.getStatus());

        stubHappyPath();
        when(membershipRepository.findByWorkspaceAndUserForUpdate(eq(WORKSPACE_ID), any()))
                .thenReturn(Optional.of(removed));

        service.createInvitation(WORKSPACE_ID, INVITED_EMAIL, INVITER_ID);

        assertEquals(MembershipStatus.INVITED, removed.getStatus());
        assertNull(removed.getJoinedAt());
        assertTrue(removed.getRoles().isEmpty());
        verify(membershipRepository, never()).save(any());
    }

    @Test
    void shouldRejectActiveMembership() {
        WorkspaceMembership active = new WorkspaceMembership(activeWorkspace, activeInvitedUser);

        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(activeWorkspace));
        when(userAccountRepository.findByEmailForUpdate(INVITED_EMAIL))
                .thenReturn(Optional.of(activeInvitedUser));
        when(membershipRepository.findByWorkspaceAndUserForUpdate(eq(WORKSPACE_ID), any()))
                .thenReturn(Optional.of(active));

        assertThrows(IllegalStateException.class,
                () -> service.createInvitation(WORKSPACE_ID, INVITED_EMAIL, INVITER_ID));

        verifyNoInteractions(invitationRepository, tokenGenerator, auditLogService);
    }

    @Test
    void shouldRejectSuspendedMembership() {
        WorkspaceMembership suspended = new WorkspaceMembership(activeWorkspace, activeInvitedUser);
        suspended.suspend();

        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(activeWorkspace));
        when(userAccountRepository.findByEmailForUpdate(INVITED_EMAIL))
                .thenReturn(Optional.of(activeInvitedUser));
        when(membershipRepository.findByWorkspaceAndUserForUpdate(eq(WORKSPACE_ID), any()))
                .thenReturn(Optional.of(suspended));

        assertThrows(IllegalStateException.class,
                () -> service.createInvitation(WORKSPACE_ID, INVITED_EMAIL, INVITER_ID));

        verifyNoInteractions(invitationRepository, tokenGenerator, auditLogService);
    }

    @Test
    void shouldRejectInactiveWorkspace() {
        Workspace suspendedWorkspace = mock(Workspace.class);
        when(suspendedWorkspace.getStatus()).thenReturn(WorkspaceStatus.SUSPENDED);
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(suspendedWorkspace));

        assertThrows(IllegalStateException.class,
                () -> service.createInvitation(WORKSPACE_ID, INVITED_EMAIL, INVITER_ID));

        verifyNoInteractions(userAccountRepository, membershipRepository,
                invitationRepository, tokenGenerator, auditLogService);
    }

    @Test
    void shouldRejectInactiveInvitedUser() {
        UserAccount inactive = mock(UserAccount.class);
        when(inactive.isActive()).thenReturn(false);

        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(activeWorkspace));
        when(userAccountRepository.findByEmailForUpdate(INVITED_EMAIL))
                .thenReturn(Optional.of(inactive));

        assertThrows(IllegalStateException.class,
                () -> service.createInvitation(WORKSPACE_ID, INVITED_EMAIL, INVITER_ID));

        verifyNoInteractions(membershipRepository, invitationRepository,
                tokenGenerator, auditLogService);
    }

    @Test
    void shouldPropagateAuditFailure() {
        stubHappyPath();
        when(membershipRepository.findByWorkspaceAndUserForUpdate(eq(WORKSPACE_ID), any()))
                .thenReturn(Optional.empty());
        when(auditLogService.recordSuccess(
                any(), any(), anyString(), anyString(), anyString(), anyMap()))
                .thenThrow(new IllegalStateException("audit unavailable"));

        assertThrows(IllegalStateException.class,
                () -> service.createInvitation(WORKSPACE_ID, INVITED_EMAIL, INVITER_ID));

        verify(invitationRepository).save(any(WorkspaceMemberInvitation.class));
    }
}
