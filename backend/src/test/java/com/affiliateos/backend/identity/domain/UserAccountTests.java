package com.affiliateos.backend.identity.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class UserAccountTests {

    private UserAccount newUser() {
        return new UserAccount(
                "lifecycle@example.com",
                "Lifecycle Test User",
                "test-password-hash"
        );
    }

    @Test
    void newAccountMustStartPendingVerification() {
        UserAccount user = newUser();

        assertEquals(
                UserStatus.PENDING_VERIFICATION,
                user.getStatus()
        );
        assertNull(user.getEmailVerifiedAt());
        assertFalse(user.isActive());
    }

    @Test
    void emailVerificationMustActivatePendingAccount() {
        UserAccount user = newUser();

        user.markEmailVerified();

        assertEquals(UserStatus.ACTIVE, user.getStatus());
        assertNotNull(user.getEmailVerifiedAt());
        assertTrue(user.isActive());
    }

    @Test
    void repeatedVerificationOfActiveAccountMustBeIdempotent() {
        UserAccount user = newUser();

        user.markEmailVerified();
        Instant originalVerifiedAt = user.getEmailVerifiedAt();

        user.markEmailVerified();

        assertEquals(UserStatus.ACTIVE, user.getStatus());
        assertEquals(originalVerifiedAt, user.getEmailVerifiedAt());
    }

    @Test
    void lockedAccountMustNotBeReactivatedByEmailVerification() {
        UserAccount user = newUser();
        user.lock();

        assertThrows(
                IllegalStateException.class,
                user::markEmailVerified
        );

        assertEquals(UserStatus.LOCKED, user.getStatus());
        assertNull(user.getEmailVerifiedAt());
    }

    @Test
    void disabledAccountMustNotBeReactivatedByEmailVerification() {
        UserAccount user = newUser();
        user.disable();

        assertThrows(
                IllegalStateException.class,
                user::markEmailVerified
        );

        assertEquals(UserStatus.DISABLED, user.getStatus());
        assertNull(user.getEmailVerifiedAt());
    }

    @Test
    void deletedAccountMustNotBeReactivatedByEmailVerification() {
        UserAccount user = newUser();
        user.markDeleted();

        Instant deletedAt = user.getDeletedAt();

        assertThrows(
                IllegalStateException.class,
                user::markEmailVerified
        );

        assertEquals(UserStatus.DELETED, user.getStatus());
        assertNull(user.getEmailVerifiedAt());
        assertEquals(deletedAt, user.getDeletedAt());
    }
}
