package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMembershipResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkspaceMembershipQueryServiceTests {

    private static final UUID WORKSPACE_ID = UUID.randomUUID();
    private static final UUID REQUESTER_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();
    private static final String TARGET_EMAIL = "invitee@example.test";
    private static final Pageable PAGE = PageRequest.of(0, 20);

    @Mock
    private WorkspaceMembershipRepository membershipRepository;
    @Mock
    private WorkspaceAuthorizationService authorizationService;

    private WorkspaceMembershipQueryService service;
    private WorkspaceMembership membership;

    @BeforeEach
    void setUp() {
        service = new WorkspaceMembershipQueryService(
                membershipRepository,
                authorizationService
        );

        membership = mock(WorkspaceMembership.class);
        UserAccount user = mock(UserAccount.class);
        Role role = mock(Role.class);

        lenient().when(user.getId()).thenReturn(TARGET_ID);
        lenient().when(user.getEmail()).thenReturn(TARGET_EMAIL);
        lenient().when(user.getDisplayName()).thenReturn("Invitee");
        lenient().when(role.getCode()).thenReturn("MEMBER");
        lenient().when(role.getName()).thenReturn("Member");
        lenient().when(membership.getId()).thenReturn(UUID.randomUUID());
        lenient().when(membership.getUser()).thenReturn(user);
        lenient().when(membership.getRoles()).thenReturn(Set.of(role));
        lenient().when(membership.getStatus()).thenReturn(MembershipStatus.ACTIVE);
    }

    @Test
    void listMembersShouldExcludeRemovedByDefaultAndMaskEmailForNonManagers() {
        when(membershipRepository.findAllByWorkspace_IdAndStatusNot(
                WORKSPACE_ID, MembershipStatus.REMOVED, PAGE
        )).thenReturn(new PageImpl<>(List.of(membership), PAGE, 1));
        when(authorizationService.hasPermission(
                REQUESTER_ID, WORKSPACE_ID, "members:manage"
        )).thenReturn(false);

        Page<WorkspaceMembershipResponse> result =
                service.listMembers(REQUESTER_ID, WORKSPACE_ID, PAGE, false);

        assertEquals(1, result.getTotalElements());
        assertEquals("i***@example.test", result.getContent().getFirst().email());
        verify(authorizationService).requirePermission(
                REQUESTER_ID, WORKSPACE_ID, "members:read");
        verify(membershipRepository).findAllByWorkspace_IdAndStatusNot(
                WORKSPACE_ID, MembershipStatus.REMOVED, PAGE);
        verify(membershipRepository, never())
                .findAllByWorkspace_Id(any(), any());
    }

    @Test
    void listMembersShouldIncludeRemovedAndShowEmailForManagersWhenRequested() {
        when(membershipRepository.findAllByWorkspace_Id(WORKSPACE_ID, PAGE))
                .thenReturn(new PageImpl<>(List.of(membership), PAGE, 1));
        when(authorizationService.hasPermission(
                REQUESTER_ID, WORKSPACE_ID, "members:manage"
        )).thenReturn(true);

        Page<WorkspaceMembershipResponse> result =
                service.listMembers(REQUESTER_ID, WORKSPACE_ID, PAGE, true);

        assertEquals(TARGET_EMAIL, result.getContent().getFirst().email());
        verify(membershipRepository).findAllByWorkspace_Id(WORKSPACE_ID, PAGE);
        verify(membershipRepository, never())
                .findAllByWorkspace_IdAndStatusNot(any(), any(), any());
    }

    @Test
    void listMembersShouldRejectIncludeRemovedWithoutManagePermission() {
        when(authorizationService.hasPermission(
                REQUESTER_ID, WORKSPACE_ID, "members:manage"
        )).thenReturn(false);

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                service.listMembers(REQUESTER_ID, WORKSPACE_ID, PAGE, true));

        verify(membershipRepository, never())
                .findAllByWorkspace_Id(any(), any());
        verify(membershipRepository, never())
                .findAllByWorkspace_IdAndStatusNot(any(), any(), any());
    }

    @Test
    void getMemberShouldShowOwnEmailEvenForNonManagers() {
        when(membershipRepository.findByWorkspace_IdAndUser_Id(
                WORKSPACE_ID, TARGET_ID
        )).thenReturn(Optional.of(membership));
        when(authorizationService.hasPermission(
                TARGET_ID, WORKSPACE_ID, "members:manage"
        )).thenReturn(false);

        WorkspaceMembershipResponse response =
                service.getMember(TARGET_ID, WORKSPACE_ID, TARGET_ID);

        assertEquals(TARGET_EMAIL, response.email());
    }

    @Test
    void getMemberShouldMaskOtherMembersEmailForNonManagers() {
        when(membershipRepository.findByWorkspace_IdAndUser_Id(
                WORKSPACE_ID, TARGET_ID
        )).thenReturn(Optional.of(membership));
        when(authorizationService.hasPermission(
                REQUESTER_ID, WORKSPACE_ID, "members:manage"
        )).thenReturn(false);

        WorkspaceMembershipResponse response =
                service.getMember(REQUESTER_ID, WORKSPACE_ID, TARGET_ID);

        assertEquals("i***@example.test", response.email());
    }

    @Test
    void getMemberShouldShowEmailForManagers() {
        when(membershipRepository.findByWorkspace_IdAndUser_Id(
                WORKSPACE_ID, TARGET_ID
        )).thenReturn(Optional.of(membership));
        when(authorizationService.hasPermission(
                REQUESTER_ID, WORKSPACE_ID, "members:manage"
        )).thenReturn(true);

        WorkspaceMembershipResponse response =
                service.getMember(REQUESTER_ID, WORKSPACE_ID, TARGET_ID);

        assertEquals(TARGET_EMAIL, response.email());
    }

    @Test
    void getMemberShouldRejectRemovedMembership() {
        when(membership.getStatus()).thenReturn(MembershipStatus.REMOVED);
        when(membershipRepository.findByWorkspace_IdAndUser_Id(
                WORKSPACE_ID, TARGET_ID
        )).thenReturn(Optional.of(membership));
        when(authorizationService.hasPermission(
                REQUESTER_ID, WORKSPACE_ID, "members:manage"
        )).thenReturn(true);

        assertThrows(WorkspaceMemberNotFoundException.class, () ->
                service.getMember(REQUESTER_ID, WORKSPACE_ID, TARGET_ID));
    }

    @Test
    void getMemberShouldRejectMissingOrForeignMembership() {
        when(membershipRepository.findByWorkspace_IdAndUser_Id(
                WORKSPACE_ID, TARGET_ID
        )).thenReturn(Optional.empty());
        when(authorizationService.hasPermission(
                REQUESTER_ID, WORKSPACE_ID, "members:manage"
        )).thenReturn(true);

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                service.getMember(REQUESTER_ID, WORKSPACE_ID, TARGET_ID));
    }
}
