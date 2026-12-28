package com.affiliateos.backend.membership.domain;

import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.workspace.domain.Workspace;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class WorkspaceMemberInvitationTests {

    private static final String VALID_HASH = "a".repeat(64);

    private WorkspaceMemberInvitation newInvitation(Instant expiresAt) {
        return new WorkspaceMemberInvitation(
                mock(Workspace.class),
                mock(UserAccount.class),
                mock(UserAccount.class),
                VALID_HASH,
                expiresAt
        );
    }

    @Test
    void shouldStartAsPending() {
        WorkspaceMemberInvitation invitation =
                newInvitation(Instant.now().plusSeconds(3600));

        assertEquals(
                WorkspaceMemberInvitationStatus.PENDING,
                invitation.getStatus()
        );
        assertNotNull(invitation.getCreatedAt());
        assertNull(invitation.getAcceptedAt());
        assertNull(invitation.getRevokedAt());
    }

    @Test
    void shouldAcceptUsableInvitation() {
        WorkspaceMemberInvitation invitation =
                newInvitation(Instant.now().plusSeconds(3600));
        Instant acceptedAt = Instant.now();

        invitation.accept(acceptedAt);

        assertEquals(
                WorkspaceMemberInvitationStatus.ACCEPTED,
                invitation.getStatus()
        );
        assertEquals(acceptedAt, invitation.getAcceptedAt());
        assertNull(invitation.getRevokedAt());
    }

    @Test
    void shouldRevokePendingInvitation() {
        WorkspaceMemberInvitation invitation =
                newInvitation(Instant.now().plusSeconds(3600));
        Instant revokedAt = Instant.now();

        invitation.revoke(revokedAt);

        assertEquals(
                WorkspaceMemberInvitationStatus.REVOKED,
                invitation.getStatus()
        );
        assertEquals(revokedAt, invitation.getRevokedAt());
        assertNull(invitation.getAcceptedAt());
    }

    @Test
    void shouldRejectAcceptingExpiredInvitation() {
        Instant expiresAt = Instant.now().plusSeconds(3600);
        WorkspaceMemberInvitation invitation = newInvitation(expiresAt);

        assertFalse(invitation.isUsableAt(expiresAt));
        assertThrows(
                IllegalStateException.class,
                () -> invitation.accept(expiresAt)
        );
        assertEquals(
                WorkspaceMemberInvitationStatus.PENDING,
                invitation.getStatus()
        );
    }

    @Test
    void shouldRejectAcceptingInvitationTwice() {
        WorkspaceMemberInvitation invitation =
                newInvitation(Instant.now().plusSeconds(3600));

        invitation.accept(Instant.now());

        assertThrows(
                IllegalStateException.class,
                () -> invitation.accept(Instant.now())
        );
    }

    @Test
    void shouldRejectAcceptingRevokedInvitation() {
        WorkspaceMemberInvitation invitation =
                newInvitation(Instant.now().plusSeconds(3600));

        invitation.revoke(Instant.now());

        assertThrows(
                IllegalStateException.class,
                () -> invitation.accept(Instant.now())
        );
    }

    @Test
    void shouldRejectRevokingNonPendingInvitation() {
        WorkspaceMemberInvitation invitation =
                newInvitation(Instant.now().plusSeconds(3600));

        invitation.accept(Instant.now());

        assertThrows(
                IllegalStateException.class,
                () -> invitation.revoke(Instant.now())
        );
    }

    @Test
    void shouldRejectInvalidTokenHash() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new WorkspaceMemberInvitation(
                        mock(Workspace.class),
                        mock(UserAccount.class),
                        mock(UserAccount.class),
                        "invalid",
                        Instant.now().plusSeconds(3600)
                )
        );
    }
}
