package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitation;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitationStatus;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMemberInvitationRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkspaceMemberInvitationRevocationServiceTests {

    private static final UUID WORKSPACE_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final UUID INVITED_USER_ID = UUID.randomUUID();
    private static final UUID INVITATION_ID = UUID.randomUUID();
    private static final String TOKEN_HASH = "b".repeat(64);
    private static final Instant FIXED_NOW =
            Instant.parse("2026-12-29T00:00:00Z");
    private static final String REVOKED_ACTION =
            "WORKSPACE_MEMBER_INVITATION_REVOKED";
    private static final String INVITATION_RESOURCE =
            "WORKSPACE_MEMBER_INVITATION";

    @Mock
    private WorkspaceRepository workspaceRepository;
    @Mock
    private WorkspaceMemberInvitationRepository invitationRepository;
    @Mock
    private WorkspaceAuthorizationService authorizationService;
    @Mock
    private AuditLogService auditLogService;

    private Workspace workspace;
    private WorkspaceMemberInvitation invitation;
    private WorkspaceMemberInvitationRevocationService service;

    @BeforeEach
    void setUp() {
        workspace = mock(Workspace.class);
        lenient().when(workspace.getId()).thenReturn(WORKSPACE_ID);

        UserAccount invitedUser = mock(UserAccount.class);
        lenient().when(invitedUser.getId()).thenReturn(INVITED_USER_ID);

        invitation = new WorkspaceMemberInvitation(
                workspace,
                invitedUser,
                mock(UserAccount.class),
                TOKEN_HASH,
                FIXED_NOW.minus(Duration.ofDays(1)),
                FIXED_NOW.plus(Duration.ofDays(6))
        );
        ReflectionTestUtils.setField(invitation, "id", INVITATION_ID);

        service = new WorkspaceMemberInvitationRevocationService(
                workspaceRepository,
                invitationRepository,
                authorizationService,
                auditLogService,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void shouldRevokePendingInvitationAndAudit() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(invitationRepository.findByIdForUpdate(INVITATION_ID, WORKSPACE_ID))
                .thenReturn(Optional.of(invitation));

        service.revokeInvitation(WORKSPACE_ID, ACTOR_ID, INVITATION_ID);

        assertEquals(WorkspaceMemberInvitationStatus.REVOKED, invitation.getStatus());
        assertEquals(FIXED_NOW, invitation.getRevokedAt());
        assertNull(invitation.getAcceptedAt());

        verify(authorizationService).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, "members:invite");
        verify(invitationRepository, never()).save(any());
        verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                REVOKED_ACTION,
                INVITATION_RESOURCE,
                INVITATION_ID.toString(),
                Map.of("invitedUserId", INVITED_USER_ID.toString())
        );
    }

    @Test
    void shouldLockWorkspaceThenActorMembershipThenInvitation() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(invitationRepository.findByIdForUpdate(INVITATION_ID, WORKSPACE_ID))
                .thenReturn(Optional.of(invitation));

        service.revokeInvitation(WORKSPACE_ID, ACTOR_ID, INVITATION_ID);

        InOrder order = inOrder(
                workspaceRepository,
                authorizationService,
                invitationRepository,
                auditLogService
        );
        order.verify(workspaceRepository).findByIdForUpdate(WORKSPACE_ID);
        order.verify(authorizationService).requirePermissionForUpdate(
                ACTOR_ID, WORKSPACE_ID, "members:invite");
        order.verify(invitationRepository)
                .findByIdForUpdate(INVITATION_ID, WORKSPACE_ID);
        order.verify(auditLogService).recordSuccess(
                ACTOR_ID,
                WORKSPACE_ID,
                REVOKED_ACTION,
                INVITATION_RESOURCE,
                INVITATION_ID.toString(),
                Map.of("invitedUserId", INVITED_USER_ID.toString())
        );
    }

    @Test
    void shouldRejectWhenWorkspaceIsMissing() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.empty());

        assertThrows(WorkspaceMemberInvitationNotFoundException.class, () ->
                service.revokeInvitation(WORKSPACE_ID, ACTOR_ID, INVITATION_ID));

        verifyNoInteractions(
                authorizationService,
                invitationRepository,
                auditLogService
        );
    }

    @Test
    void shouldRejectWhenPermissionDenied() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        doThrow(new WorkspaceAccessDeniedException())
                .when(authorizationService)
                .requirePermissionForUpdate(ACTOR_ID, WORKSPACE_ID, "members:invite");

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                service.revokeInvitation(WORKSPACE_ID, ACTOR_ID, INVITATION_ID));

        verifyNoInteractions(invitationRepository, auditLogService);
    }

    @Test
    void shouldRejectWhenInvitationIsMissing() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(invitationRepository.findByIdForUpdate(INVITATION_ID, WORKSPACE_ID))
                .thenReturn(Optional.empty());

        assertThrows(WorkspaceMemberInvitationNotFoundException.class, () ->
                service.revokeInvitation(WORKSPACE_ID, ACTOR_ID, INVITATION_ID));

        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectAlreadyRevokedInvitationWithoutAudit() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(invitationRepository.findByIdForUpdate(INVITATION_ID, WORKSPACE_ID))
                .thenReturn(Optional.of(invitation));

        Instant firstRevocation = FIXED_NOW.minusSeconds(60);
        invitation.revoke(firstRevocation);

        assertThrows(WorkspaceMemberInvitationNotPendingException.class, () ->
                service.revokeInvitation(WORKSPACE_ID, ACTOR_ID, INVITATION_ID));

        assertEquals(WorkspaceMemberInvitationStatus.REVOKED, invitation.getStatus());
        assertEquals(firstRevocation, invitation.getRevokedAt());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldRejectAcceptedInvitationWithoutAudit() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(invitationRepository.findByIdForUpdate(INVITATION_ID, WORKSPACE_ID))
                .thenReturn(Optional.of(invitation));

        Instant acceptedAt = FIXED_NOW.minusSeconds(60);
        invitation.accept(acceptedAt);

        assertThrows(WorkspaceMemberInvitationNotPendingException.class, () ->
                service.revokeInvitation(WORKSPACE_ID, ACTOR_ID, INVITATION_ID));

        assertEquals(WorkspaceMemberInvitationStatus.ACCEPTED, invitation.getStatus());
        assertNull(invitation.getRevokedAt());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldPropagateAuditFailure() {
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(invitationRepository.findByIdForUpdate(INVITATION_ID, WORKSPACE_ID))
                .thenReturn(Optional.of(invitation));
        doThrow(new IllegalStateException("Simulated audit failure"))
                .when(auditLogService)
                .recordSuccess(
                        any(), any(), anyString(), anyString(), anyString(), anyMap());

        assertThrows(IllegalStateException.class, () ->
                service.revokeInvitation(WORKSPACE_ID, ACTOR_ID, INVITATION_ID));
    }

    @Test
    void shouldRejectNullArgumentsBeforeTouchingDatabase() {
        assertThrows(NullPointerException.class, () ->
                service.revokeInvitation(null, ACTOR_ID, INVITATION_ID));
        assertThrows(NullPointerException.class, () ->
                service.revokeInvitation(WORKSPACE_ID, null, INVITATION_ID));

        verifyNoInteractions(
                workspaceRepository,
                authorizationService,
                invitationRepository,
                auditLogService
        );
    }
}
