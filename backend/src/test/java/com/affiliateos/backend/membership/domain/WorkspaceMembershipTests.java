package com.affiliateos.backend.membership.domain;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.workspace.domain.Workspace;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class WorkspaceMembershipTests {

    private WorkspaceMembership membership;

    @BeforeEach
    void setUp() {
        membership = new WorkspaceMembership(
                mock(Workspace.class),
                mock(UserAccount.class)
        );
    }

    @Test
    void shouldStartAsActiveWithJoinedAt() {
        assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
        assertNotNull(membership.getJoinedAt());
    }

    @Test
    void shouldSuspendActiveMembership() {
        membership.suspend();

        assertEquals(MembershipStatus.SUSPENDED, membership.getStatus());
    }

    @Test
    void shouldReactivateSuspendedMembership() {
        Instant originalJoinedAt = membership.getJoinedAt();

        membership.suspend();
        membership.reactivate();

        assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
        assertEquals(originalJoinedAt, membership.getJoinedAt());
    }

    @Test
    void shouldRemoveActiveMembership() {
        membership.remove();

        assertEquals(MembershipStatus.REMOVED, membership.getStatus());
    }

    @Test
    void shouldRemoveSuspendedMembership() {
        membership.suspend();
        membership.remove();

        assertEquals(MembershipStatus.REMOVED, membership.getStatus());
    }

    @Test
    void shouldRejectSuspendingNonActiveMembership() {
        membership.suspend();

        assertThrows(IllegalStateException.class, membership::suspend);
    }

    @Test
    void shouldRejectReactivatingNonSuspendedMembership() {
        assertThrows(IllegalStateException.class, membership::reactivate);
    }

    @Test
    void shouldRejectRemovingRemovedMembership() {
        membership.remove();

        assertThrows(IllegalStateException.class, membership::remove);
    }

    @Test
    void shouldRejoinRemovedMembershipAndClearPreviousRoles() {
        Role previousRole = mock(Role.class);
        membership.assignRole(previousRole);
        Instant previousJoinedAt = membership.getJoinedAt();

        membership.remove();
        membership.rejoin();

        assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
        assertTrue(membership.getRoles().isEmpty());
        assertNotNull(membership.getJoinedAt());
        assertNotEquals(previousJoinedAt, membership.getJoinedAt());
    }

    @Test
    void shouldRejectRejoiningNonRemovedMembership() {
        assertThrows(IllegalStateException.class, membership::rejoin);
    }

    @Test
    void shouldAllowRoleAssignmentToActiveMembership() {
        Role role = mock(Role.class);

        membership.assignRole(role);

        assertTrue(membership.getRoles().contains(role));
    }

    @Test
    void shouldRejectRoleAssignmentToSuspendedMembership() {
        membership.suspend();

        assertThrows(
                IllegalStateException.class,
                () -> membership.assignRole(mock(Role.class))
        );
    }

    @Test
    void shouldRejectRoleAssignmentToRemovedMembership() {
        membership.remove();

        assertThrows(
                IllegalStateException.class,
                () -> membership.assignRole(mock(Role.class))
        );
    }

    @Test
    void shouldRejectNullRole() {
        assertThrows(
                NullPointerException.class,
                () -> membership.assignRole(null)
        );
    }

    @Test
    void shouldReplaceRolesOnActiveMembership() {
        Role oldRole = mock(Role.class);
        Role adminRole = mock(Role.class);
        Role memberRole = mock(Role.class);
        membership.assignRole(oldRole);

        membership.replaceRoles(Set.of(adminRole, memberRole));

        assertEquals(Set.of(adminRole, memberRole), membership.getRoles());
    }

    @Test
    void shouldRejectReplacingRolesWithEmptySetAndKeepExistingRoles() {
        Role existing = mock(Role.class);
        membership.assignRole(existing);

        assertThrows(
                IllegalArgumentException.class,
                () -> membership.replaceRoles(Set.of())
        );

        assertEquals(Set.of(existing), membership.getRoles());
    }

    @Test
    void shouldRejectReplacingRolesWithNullRoleAndKeepExistingRoles() {
        Role existing = mock(Role.class);
        membership.assignRole(existing);
        Set<Role> roles = new HashSet<>();
        roles.add(existing);
        roles.add(null);

        assertThrows(
                NullPointerException.class,
                () -> membership.replaceRoles(roles)
        );

        assertEquals(Set.of(existing), membership.getRoles());
    }

    @Test
    void shouldRejectReplacingRolesWithNullSet() {
        Role existing = mock(Role.class);
        membership.assignRole(existing);

        assertThrows(
                NullPointerException.class,
                () -> membership.replaceRoles(null)
        );

        assertEquals(Set.of(existing), membership.getRoles());
    }

    @Test
    void shouldRejectReplacingRolesOnNonActiveMembership() {
        Role existing = mock(Role.class);
        membership.assignRole(existing);
        membership.suspend();

        assertThrows(
                IllegalStateException.class,
                () -> membership.replaceRoles(Set.of(mock(Role.class)))
        );

        assertEquals(Set.of(existing), membership.getRoles());
    }

    @Test
    void shouldExposeRolesAsUnmodifiableSet() {
        Role role = mock(Role.class);
        membership.assignRole(role);

        assertThrows(
                UnsupportedOperationException.class,
                () -> membership.getRoles().clear()
        );

        assertTrue(membership.getRoles().contains(role));
    }
}
