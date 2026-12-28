package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceMembershipResponseTests {

    @Test
    void shouldExposeFullEmailWhenVisible() {
        WorkspaceMembership membership = membership("invitee@example.test");

        assertEquals(
                "invitee@example.test",
                WorkspaceMembershipResponse.from(membership).email()
        );
        assertEquals(
                "invitee@example.test",
                WorkspaceMembershipResponse.from(membership, true).email()
        );
    }

    @Test
    void shouldMaskEmailWhenNotVisible() {
        WorkspaceMembership membership = membership("invitee@example.test");

        assertEquals(
                "i***@example.test",
                WorkspaceMembershipResponse.from(membership, false).email()
        );
    }

    @Test
    void shouldMaskMalformedEmailSafely() {
        WorkspaceMembership membership = membership("not-an-email");

        assertEquals(
                "***",
                WorkspaceMembershipResponse.from(membership, false).email()
        );
    }

    private WorkspaceMembership membership(String email) {
        WorkspaceMembership membership = mock(WorkspaceMembership.class);
        UserAccount user = mock(UserAccount.class);
        Role role = mock(Role.class);

        when(membership.getId()).thenReturn(UUID.randomUUID());
        when(membership.getUser()).thenReturn(user);
        when(membership.getRoles()).thenReturn(Set.of(role));
        when(membership.getStatus()).thenReturn(MembershipStatus.ACTIVE);
        when(user.getId()).thenReturn(UUID.randomUUID());
        when(user.getEmail()).thenReturn(email);
        when(user.getDisplayName()).thenReturn("Invitee");
        when(role.getCode()).thenReturn("MEMBER");
        when(role.getName()).thenReturn("Member");
        return membership;
    }
}
