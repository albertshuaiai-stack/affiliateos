package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMemberInvitationException.Reason;
import com.affiliateos.backend.membership.application.WorkspaceInvitationInvariantException;
import com.affiliateos.backend.membership.application.WorkspaceInvitationInvariantException.InvariantReason;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitation;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitationStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMemberInvitationRepository;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMembershipResponse;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkspaceMemberInvitationAcceptanceServiceTests {

    private static final UUID WORKSPACE_ID = UUID.randomUUID();
    private static final UUID OTHER_WORKSPACE_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID OTHER_USER_ID = UUID.randomUUID();
    private static final UUID INVITATION_ID = UUID.randomUUID();
    private static final UUID MEMBERSHIP_ID = UUID.randomUUID();
    private static final String RAW_TOKEN = "raw-invitation-token-value";
    private static final String TOKEN_HASH =
            new InvitationTokenGenerator().hashToken(RAW_TOKEN);
    private static final String ACCEPTED_ACTION =
            "WORKSPACE_MEMBER_INVITATION_ACCEPTED";
    private static final String INVITATION_RESOURCE =
            "WORKSPACE_MEMBER_INVITATION";

    @Mock
    private WorkspaceRepository workspaceRepository;
    @Mock
    private UserAccountRepository userAccountRepository;
    @Mock
    private WorkspaceMembershipRepository membershipRepository;
    @Mock
    private WorkspaceMemberInvitationRepository invitationRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private AuditLogService auditLogService;

    private Workspace workspace;
    private UserAccount invitedUser;
    private Role memberRole;
    private WorkspaceMemberInvitationAcceptanceService service;

    @BeforeEach
    void setUp() {
        workspace = newWorkspace(WORKSPACE_ID, WorkspaceStatus.ACTIVE);
        invitedUser = newUser(USER_ID, true);

        memberRole = mock(Role.class);
        lenient().when(memberRole.getCode()).thenReturn("MEMBER");
        lenient().when(memberRole.getName()).thenReturn("Member");

        service = new WorkspaceMemberInvitationAcceptanceService(
                workspaceRepository,
                userAccountRepository,
                membershipRepository,
                invitationRepository,
                roleRepository,
                new InvitationTokenGenerator(),
                auditLogService
        );
    }

    @Test
    void shouldAcceptInvitationAndActivateMembershipWithDefaultMemberRole() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = newInvitedMembership();
        stubHappyPath(invitation, membership);

        WorkspaceMembershipResponse response = service.acceptInvitation(
                WORKSPACE_ID, USER_ID, RAW_TOKEN
        );

        assertEquals(WorkspaceMemberInvitationStatus.ACCEPTED, invitation.getStatus());
        assertNotNull(invitation.getAcceptedAt());
        assertTrue(invitation.getAcceptedAt().isAfter(now.minusSeconds(1)));

        assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
        assertNotNull(membership.getJoinedAt());
        assertEquals(invitation.getAcceptedAt(), membership.getJoinedAt());
        assertEquals(Set.of(memberRole), membership.getRoles());

        assertEquals(MEMBERSHIP_ID, response.membershipId());
        assertEquals(USER_ID, response.userId());
        assertEquals("ACTIVE", response.status());
        assertEquals(membership.getJoinedAt(), response.joinedAt());
        assertEquals(1, response.roles().size());
        assertEquals("MEMBER", response.roles().get(0).code());

        verify(invitationRepository).findByTokenHash(TOKEN_HASH);
        verify(invitationRepository).findByTokenHashForUpdate(TOKEN_HASH);
        verify(roleRepository).findByCode("MEMBER");
        verify(membershipRepository, never()).save(any());
        verify(invitationRepository, never()).save(any());
        verify(auditLogService).recordSuccess(
                USER_ID,
                WORKSPACE_ID,
                ACCEPTED_ACTION,
                INVITATION_RESOURCE,
                INVITATION_ID.toString(),
                Map.of("invitedUserId", USER_ID.toString())
        );
    }

    @Test
    void shouldLockWorkspaceUserMembershipAndInvitationInOrder() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = newInvitedMembership();
        stubHappyPath(invitation, membership);

        service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN);

        InOrder order = inOrder(
                invitationRepository,
                workspaceRepository,
                userAccountRepository,
                membershipRepository,
                roleRepository,
                auditLogService
        );
        order.verify(invitationRepository).findByTokenHash(TOKEN_HASH);
        order.verify(workspaceRepository).findByIdForUpdate(WORKSPACE_ID);
        order.verify(userAccountRepository).findByIdForUpdate(USER_ID);
        order.verify(membershipRepository)
                .findByWorkspaceAndUserForUpdate(WORKSPACE_ID, USER_ID);
        order.verify(invitationRepository).findByTokenHashForUpdate(TOKEN_HASH);
        order.verify(roleRepository).findByCode("MEMBER");
        order.verify(auditLogService).recordSuccess(
                USER_ID,
                WORKSPACE_ID,
                ACCEPTED_ACTION,
                INVITATION_RESOURCE,
                INVITATION_ID.toString(),
                Map.of("invitedUserId", USER_ID.toString())
        );
    }

    @Test
    void shouldRejectBlankOrNullTokenWithoutTouchingDatabase() {
        assertRejected(Reason.TOKEN_NOT_FOUND, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, "   "));
        assertRejected(Reason.TOKEN_NOT_FOUND, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, null));

        verifyNoInteractions(
                invitationRepository,
                workspaceRepository,
                userAccountRepository,
                membershipRepository,
                roleRepository,
                auditLogService
        );
    }

    @Test
    void shouldRejectNullWorkspaceOrUserArguments() {
        assertThrows(NullPointerException.class, () ->
                service.acceptInvitation(null, USER_ID, RAW_TOKEN));
        assertThrows(NullPointerException.class, () ->
                service.acceptInvitation(WORKSPACE_ID, null, RAW_TOKEN));

        verifyNoInteractions(
                invitationRepository,
                workspaceRepository,
                userAccountRepository,
                membershipRepository,
                roleRepository,
                auditLogService
        );
    }

    @Test
    void shouldRejectUnknownTokenWithoutLockingAnything() {
        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.empty());

        assertRejected(Reason.TOKEN_NOT_FOUND, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(
                workspaceRepository,
                userAccountRepository,
                membershipRepository,
                roleRepository,
                auditLogService
        );
        verify(invitationRepository, never()).findByTokenHashForUpdate(anyString());
    }

    @Test
    void shouldRejectTokenInvitedToAnotherUserBeforeLocking() {
        UserAccount otherUser = newUser(OTHER_USER_ID, true);
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                otherUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(invitation));

        assertRejected(Reason.WRONG_USER, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(
                workspaceRepository,
                userAccountRepository,
                membershipRepository,
                roleRepository,
                auditLogService
        );
        verify(invitationRepository, never()).findByTokenHashForUpdate(anyString());
    }

    @Test
    void shouldRejectTokenForAnotherWorkspaceBeforeLocking() {
        Workspace otherWorkspace =
                newWorkspace(OTHER_WORKSPACE_ID, WorkspaceStatus.ACTIVE);
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                otherWorkspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(invitation));

        assertRejected(Reason.WRONG_WORKSPACE, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(
                workspaceRepository,
                userAccountRepository,
                membershipRepository,
                roleRepository,
                auditLogService
        );
        verify(invitationRepository, never()).findByTokenHashForUpdate(anyString());
    }

    @Test
    void shouldRejectWhenWorkspaceIsMissing() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(invitation));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.empty());

        assertRejected(Reason.WORKSPACE_UNAVAILABLE, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(
                userAccountRepository,
                membershipRepository,
                roleRepository,
                auditLogService
        );
        verify(invitationRepository, never()).findByTokenHashForUpdate(anyString());
    }

    @Test
    void shouldRejectInactiveWorkspace() {
        workspace = newWorkspace(WORKSPACE_ID, WorkspaceStatus.SUSPENDED);
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(invitation));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));

        assertRejected(Reason.WORKSPACE_UNAVAILABLE, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(
                userAccountRepository,
                membershipRepository,
                roleRepository,
                auditLogService
        );
        verify(invitationRepository, never()).findByTokenHashForUpdate(anyString());
    }

    @Test
    void shouldRejectWhenInvitedUserIsMissing() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(invitation));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.empty());

        assertRejected(Reason.USER_UNAVAILABLE, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(
                membershipRepository,
                roleRepository,
                auditLogService
        );
        verify(invitationRepository, never()).findByTokenHashForUpdate(anyString());
    }

    @Test
    void shouldRejectInactiveInvitedUser() {
        invitedUser = newUser(USER_ID, false);
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(invitation));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(invitedUser));

        assertRejected(Reason.USER_UNAVAILABLE, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(
                membershipRepository,
                roleRepository,
                auditLogService
        );
        verify(invitationRepository, never()).findByTokenHashForUpdate(anyString());
    }

    @Test
    void shouldRejectWhenMembershipIsMissing() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        stubHappyPath(invitation, null);

        assertRejected(Reason.MEMBERSHIP_NOT_INVITED, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verify(invitationRepository).findByTokenHashForUpdate(TOKEN_HASH);
        verify(membershipRepository, never()).save(any());
        verifyNoInteractions(roleRepository, auditLogService);
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, invitation.getStatus());
    }

    @Test
    void shouldRejectWhenMembershipIsNotInvited() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = new WorkspaceMembership(workspace, invitedUser);
        stubHappyPath(invitation, membership);

        assertRejected(Reason.MEMBERSHIP_NOT_INVITED, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verify(membershipRepository, never()).save(any());
        verifyNoInteractions(roleRepository, auditLogService);
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, invitation.getStatus());
        assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
        assertTrue(membership.getRoles().isEmpty());
    }

    @Test
    void shouldRejectWhenInvitedMembershipAlreadyHasRoles() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = newInvitedMembership();
        Role strayRole = mock(Role.class);
        rolesOf(membership).add(strayRole);
        stubHappyPath(invitation, membership);

        WorkspaceInvitationInvariantException exception = assertThrows(
                WorkspaceInvitationInvariantException.class,
                () -> service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN)
        );

        assertEquals(
                InvariantReason.INVITED_MEMBERSHIP_HAS_ROLES,
                exception.getReason()
        );

        verifyNoInteractions(roleRepository, auditLogService);
        verify(membershipRepository, never()).save(any());
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, invitation.getStatus());
        assertEquals(MembershipStatus.INVITED, membership.getStatus());
        assertNull(membership.getJoinedAt());
        assertEquals(Set.of(strayRole), membership.getRoles());
    }

    @SuppressWarnings("unchecked")
    private Set<Role> rolesOf(WorkspaceMembership membership) {
        return (Set<Role>) ReflectionTestUtils.getField(membership, "roles");
    }

    @Test
    void shouldRejectAlreadyAcceptedInvitation() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = newInvitedMembership();
        stubHappyPath(invitation, membership);

        Instant acceptedAt = now.minusSeconds(30);
        membership.acceptInvitation(acceptedAt);
        invitation.accept(acceptedAt);

        assertRejected(Reason.ALREADY_ACCEPTED, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(roleRepository, auditLogService);
        assertEquals(WorkspaceMemberInvitationStatus.ACCEPTED, invitation.getStatus());
        assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
    }

    @Test
    void shouldRejectRevokedInvitation() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = newInvitedMembership();
        stubHappyPath(invitation, membership);

        invitation.revoke(now.minusSeconds(30));

        assertRejected(Reason.REVOKED, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(roleRepository, auditLogService);
        assertEquals(WorkspaceMemberInvitationStatus.REVOKED, invitation.getStatus());
        assertEquals(MembershipStatus.INVITED, membership.getStatus());
        assertNull(membership.getJoinedAt());
        assertTrue(membership.getRoles().isEmpty());
    }

    @Test
    void shouldRejectExpiredInvitation() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(8)),
                now.minus(Duration.ofDays(1))
        );
        WorkspaceMembership membership = newInvitedMembership();
        stubHappyPath(invitation, membership);

        assertRejected(Reason.EXPIRED, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(roleRepository, auditLogService);
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, invitation.getStatus());
        assertNull(invitation.getAcceptedAt());
        assertEquals(MembershipStatus.INVITED, membership.getStatus());
        assertNull(membership.getJoinedAt());
        assertTrue(membership.getRoles().isEmpty());
    }

    @Test
    void shouldRejectWhenLockedInvitationHashDoesNotMatch() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation discovered = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        String otherHash = new InvitationTokenGenerator().hashToken("another-token");
        WorkspaceMemberInvitation locked = newInvitationWithHash(otherHash);
        WorkspaceMembership membership = newInvitedMembership();

        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(discovered));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(invitedUser));
        when(membershipRepository.findByWorkspaceAndUserForUpdate(WORKSPACE_ID, USER_ID))
                .thenReturn(Optional.of(membership));
        when(invitationRepository.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(locked));

        assertRejected(Reason.TOKEN_NOT_FOUND, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(roleRepository, auditLogService);
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, locked.getStatus());
        assertEquals(MembershipStatus.INVITED, membership.getStatus());
    }

    @Test
    void shouldRejectWhenLockedInvitationBelongsToAnotherWorkspace() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation discovered = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        Workspace otherWorkspace =
                newWorkspace(OTHER_WORKSPACE_ID, WorkspaceStatus.ACTIVE);
        WorkspaceMemberInvitation locked = newInvitation(
                otherWorkspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = newInvitedMembership();

        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(discovered));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(invitedUser));
        when(membershipRepository.findByWorkspaceAndUserForUpdate(WORKSPACE_ID, USER_ID))
                .thenReturn(Optional.of(membership));
        when(invitationRepository.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(locked));

        assertRejected(Reason.WRONG_WORKSPACE, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(roleRepository, auditLogService);
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, locked.getStatus());
        assertEquals(MembershipStatus.INVITED, membership.getStatus());
    }

    @Test
    void shouldRejectWhenLockedInvitationBelongsToAnotherUser() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation discovered = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        UserAccount otherUser = newUser(OTHER_USER_ID, true);
        WorkspaceMemberInvitation locked = newInvitation(
                workspace,
                otherUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = newInvitedMembership();

        when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(discovered));
        when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(invitedUser));
        when(membershipRepository.findByWorkspaceAndUserForUpdate(WORKSPACE_ID, USER_ID))
                .thenReturn(Optional.of(membership));
        when(invitationRepository.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(locked));

        assertRejected(Reason.WRONG_USER, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verifyNoInteractions(roleRepository, auditLogService);
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, locked.getStatus());
        assertEquals(MembershipStatus.INVITED, membership.getStatus());
    }

    @Test
    void shouldRejectWhenDefaultMemberRoleIsMissing() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = newInvitedMembership();
        stubHappyPath(invitation, membership);
        when(roleRepository.findByCode("MEMBER")).thenReturn(Optional.empty());

        WorkspaceInvitationInvariantException exception = assertThrows(
                WorkspaceInvitationInvariantException.class,
                () -> service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN)
        );

        assertEquals(
                InvariantReason.DEFAULT_MEMBER_ROLE_MISSING,
                exception.getReason()
        );
        verify(roleRepository).findByCode("MEMBER");
        verifyNoInteractions(auditLogService);
        assertEquals(WorkspaceMemberInvitationStatus.PENDING, invitation.getStatus());
        assertEquals(MembershipStatus.INVITED, membership.getStatus());
        assertTrue(membership.getRoles().isEmpty());
    }

    @Test
    void shouldPropagateAuditFailure() {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation = newInvitation(
                workspace,
                invitedUser,
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(6))
        );
        WorkspaceMembership membership = newInvitedMembership();
        stubHappyPath(invitation, membership);
        doThrow(new IllegalStateException("audit unavailable"))
                .when(auditLogService)
                .recordSuccess(
                        any(),
                        any(),
                        anyString(),
                        anyString(),
                        anyString(),
                        anyMap()
                );

        assertThrows(IllegalStateException.class, () ->
                service.acceptInvitation(WORKSPACE_ID, USER_ID, RAW_TOKEN));

        verify(auditLogService).recordSuccess(
                USER_ID,
                WORKSPACE_ID,
                ACCEPTED_ACTION,
                INVITATION_RESOURCE,
                INVITATION_ID.toString(),
                Map.of("invitedUserId", USER_ID.toString())
        );
        assertEquals(WorkspaceMemberInvitationStatus.ACCEPTED, invitation.getStatus());
        assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
    }

    private void assertRejected(
            Reason expectedReason,
            Executable action
    ) {
        InvalidWorkspaceMemberInvitationException exception =
                assertThrows(InvalidWorkspaceMemberInvitationException.class, action);
        assertEquals(expectedReason, exception.getReason());
        assertEquals(
                "Workspace member invitation cannot be accepted.",
                exception.getMessage()
        );
    }

    private void stubHappyPath(
            WorkspaceMemberInvitation invitation,
            WorkspaceMembership membership
    ) {
        lenient().when(invitationRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(invitation));
        lenient().when(workspaceRepository.findByIdForUpdate(WORKSPACE_ID))
                .thenReturn(Optional.of(workspace));
        lenient().when(userAccountRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(invitedUser));
        lenient().when(membershipRepository.findByWorkspaceAndUserForUpdate(
                WORKSPACE_ID, USER_ID
        )).thenReturn(Optional.ofNullable(membership));
        lenient().when(invitationRepository.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(invitation));
        lenient().when(roleRepository.findByCode("MEMBER"))
                .thenReturn(Optional.of(memberRole));
    }

    private Workspace newWorkspace(UUID id, WorkspaceStatus status) {
        Workspace newWorkspace = mock(Workspace.class);
        lenient().when(newWorkspace.getId()).thenReturn(id);
        lenient().when(newWorkspace.getStatus()).thenReturn(status);
        return newWorkspace;
    }

    private UserAccount newUser(UUID id, boolean active) {
        UserAccount user = mock(UserAccount.class);
        lenient().when(user.getId()).thenReturn(id);
        lenient().when(user.isActive()).thenReturn(active);
        lenient().when(user.getEmail()).thenReturn("user-" + id + "@example.com");
        lenient().when(user.getDisplayName()).thenReturn("Integration Invitee");
        return user;
    }

    private WorkspaceMemberInvitation newInvitation(
            Workspace invitationWorkspace,
            UserAccount invitationUser,
            Instant createdAt,
            Instant expiresAt
    ) {
        WorkspaceMemberInvitation invitation =
                new WorkspaceMemberInvitation(
                        invitationWorkspace,
                        invitationUser,
                        mock(UserAccount.class),
                        TOKEN_HASH,
                        createdAt,
                        expiresAt
                );
        ReflectionTestUtils.setField(invitation, "id", INVITATION_ID);
        return invitation;
    }

    private WorkspaceMemberInvitation newInvitationWithHash(String tokenHash) {
        Instant now = Instant.now();
        WorkspaceMemberInvitation invitation =
                new WorkspaceMemberInvitation(
                        workspace,
                        invitedUser,
                        mock(UserAccount.class),
                        tokenHash,
                        now.minus(Duration.ofDays(1)),
                        now.plus(Duration.ofDays(6))
                );
        ReflectionTestUtils.setField(invitation, "id", INVITATION_ID);
        return invitation;
    }

    private WorkspaceMembership newInvitedMembership() {
        WorkspaceMembership membership =
                WorkspaceMembership.invited(workspace, invitedUser);
        ReflectionTestUtils.setField(membership, "id", MEMBERSHIP_ID);
        return membership;
    }
}
