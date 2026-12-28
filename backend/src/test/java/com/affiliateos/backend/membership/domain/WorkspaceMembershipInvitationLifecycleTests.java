package com.affiliateos.backend.membership.domain;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.workspace.domain.Workspace;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class WorkspaceMembershipInvitationLifecycleTests {

    private Workspace workspace() {
        return mock(Workspace.class);
    }

    private UserAccount user() {
        return mock(UserAccount.class);
    }

    @Test
    void invitedFactoryShouldCreateInvitedMembershipWithoutJoinedAt() {
        WorkspaceMembership membership =
                WorkspaceMembership.invited(workspace(), user());

        assertEquals(MembershipStatus.INVITED, membership.getStatus());
        assertNull(membership.getJoinedAt());
        assertTrue(membership.getRoles().isEmpty());
    }

    @Test
    void rejoinShouldPreserveExistingSemantics() {
        WorkspaceMembership membership =
                new WorkspaceMembership(workspace(), user());
        Role role = mock(Role.class);
        membership.assignRole(role);
        membership.remove();

        membership.rejoin();

        assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
        assertNotNull(membership.getJoinedAt());
        assertTrue(membership.getRoles().isEmpty());
    }

    @Test
    void shouldMarkRejoinedMembershipAsInvitedAndClearJoinedAt() {
        WorkspaceMembership membership =
                new WorkspaceMembership(workspace(), user());
        membership.remove();
        membership.rejoin();

        membership.markInvitedAfterRejoin();

        assertEquals(MembershipStatus.INVITED, membership.getStatus());
        assertNull(membership.getJoinedAt());
        assertTrue(membership.getRoles().isEmpty());
    }

    @Test
    void shouldAcceptInvitationAndSetJoinedAt() {
        WorkspaceMembership membership =
                WorkspaceMembership.invited(workspace(), user());
        Instant acceptedAt = Instant.parse("2026-12-28T12:00:00Z");

        membership.acceptInvitation(acceptedAt);

        assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
        assertEquals(acceptedAt, membership.getJoinedAt());
    }

    @Test
    void shouldRejectAcceptingNonInvitedMembership() {
        WorkspaceMembership membership =
                new WorkspaceMembership(workspace(), user());

        assertThrows(
                IllegalStateException.class,
                () -> membership.acceptInvitation(Instant.now())
        );
    }

    @Test
    void shouldRejectNullAcceptanceTime() {
        WorkspaceMembership membership =
                WorkspaceMembership.invited(workspace(), user());

        assertThrows(
                NullPointerException.class,
                () -> membership.acceptInvitation(null)
        );
    }

    @Test
    void shouldRejectMarkingNonActiveMembershipAsInvited() {
        WorkspaceMembership membership =
                WorkspaceMembership.invited(workspace(), user());

        assertThrows(
                IllegalStateException.class,
                membership::markInvitedAfterRejoin
        );
    }

    @Test
    void shouldRejectAcceptingInvitationWhenMembershipAlreadyHasRoles() {
        WorkspaceMembership membership =
                WorkspaceMembership.invited(workspace(), user());
        Role strayRole = mock(Role.class);
        rolesOf(membership).add(strayRole);

        assertThrows(
                IllegalStateException.class,
                () -> membership.acceptInvitation(Instant.now())
        );

        assertEquals(MembershipStatus.INVITED, membership.getStatus());
        assertNull(membership.getJoinedAt());
        assertEquals(Set.of(strayRole), membership.getRoles());
    }

    @SuppressWarnings("unchecked")
    private Set<Role> rolesOf(WorkspaceMembership membership) {
        return (Set<Role>) ReflectionTestUtils.getField(membership, "roles");
    }
}
