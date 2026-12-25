package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.domain.EmailVerificationToken;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.domain.UserStatus;
import com.affiliateos.backend.identity.infrastructure.EmailVerificationTokenRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTests {

    private static final String RAW_TOKEN = "valid-raw-verification-token";
    private static final String TOKEN_HASH = "a".repeat(64);

    @Mock
    private UserAccountRepository userRepository;

    @Mock
    private EmailVerificationTokenRepository tokenRepository;

    @Mock
    private EmailVerificationTokenGenerator tokenGenerator;

    @Mock
    private EmailVerificationToken candidateToken;

    @Mock
    private EmailVerificationToken lockedToken;

    @Mock
    private UserAccount user;

    @Mock
    private UserAccount differentUser;

    private EmailVerificationService service;

    private UUID userId;

    @BeforeEach
    void setUp() {
        service = new EmailVerificationService(
                userRepository,
                tokenRepository,
                tokenGenerator
        );

        userId = UUID.randomUUID();

        when(tokenGenerator.hashToken(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);
    }

    private void stubInitialLookup() {
        when(tokenRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(candidateToken));

        when(candidateToken.getUser()).thenReturn(user);
        when(user.getId()).thenReturn(userId);
    }

    private void stubUserLock() {
        when(userRepository.findByIdForUpdate(userId))
                .thenReturn(Optional.of(user));
    }

    private void stubLockedTokenLookup() {
        when(tokenRepository.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(lockedToken));

        when(lockedToken.getUser()).thenReturn(user);
    }

    @Test
    void successfulVerificationMustLockUserBeforeToken() {
        stubInitialLookup();
        stubUserLock();
        stubLockedTokenLookup();

        when(user.getStatus())
                .thenReturn(UserStatus.PENDING_VERIFICATION);

        when(lockedToken.isUsableAt(any(Instant.class)))
                .thenReturn(true);

        service.verify(RAW_TOKEN);

        InOrder order = inOrder(tokenRepository, userRepository);

        order.verify(tokenRepository).findByTokenHash(TOKEN_HASH);
        order.verify(userRepository).findByIdForUpdate(userId);
        order.verify(tokenRepository).findByTokenHashForUpdate(TOKEN_HASH);

        verify(lockedToken).consume(any(Instant.class));
        verify(user).markEmailVerified();
    }

    @Test
    void unknownTokenMustBeRejected() {
        when(tokenRepository.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidEmailVerificationTokenException.class,
                () -> service.verify(RAW_TOKEN)
        );

        verifyNoInteractions(userRepository);
        verify(tokenRepository, never())
                .findByTokenHashForUpdate(anyString());
    }

    @Test
    void missingUserMustBeRejected() {
        stubInitialLookup();

        when(userRepository.findByIdForUpdate(userId))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidEmailVerificationTokenException.class,
                () -> service.verify(RAW_TOKEN)
        );

        verify(tokenRepository, never())
                .findByTokenHashForUpdate(anyString());
    }

    @Test
    void tokenMustBeReloadedAfterUserLock() {
        stubInitialLookup();
        stubUserLock();

        when(tokenRepository.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidEmailVerificationTokenException.class,
                () -> service.verify(RAW_TOKEN)
        );

        verify(tokenRepository).findByTokenHashForUpdate(TOKEN_HASH);
        verify(user, never()).markEmailVerified();
    }

    @Test
    void lockedTokenMustBelongToTheInitiallyDiscoveredUser() {
        stubInitialLookup();
        stubUserLock();

        when(tokenRepository.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(lockedToken));

        when(lockedToken.getUser()).thenReturn(differentUser);
        when(differentUser.getId()).thenReturn(UUID.randomUUID());

        assertThrows(
                InvalidEmailVerificationTokenException.class,
                () -> service.verify(RAW_TOKEN)
        );

        verify(lockedToken, never()).consume(any(Instant.class));
        verify(user, never()).markEmailVerified();
    }

    @Test
    void expiredOrConsumedOrRevokedTokenMustBeRejected() {
        stubInitialLookup();
        stubUserLock();
        stubLockedTokenLookup();

        when(user.getStatus())
                .thenReturn(UserStatus.PENDING_VERIFICATION);

        when(lockedToken.isUsableAt(any(Instant.class)))
                .thenReturn(false);

        assertThrows(
                InvalidEmailVerificationTokenException.class,
                () -> service.verify(RAW_TOKEN)
        );

        verify(lockedToken, never()).consume(any(Instant.class));
        verify(user, never()).markEmailVerified();
    }

    @Test
    void activeAccountMustNotBeActivatedAgain() {
        assertNonPendingAccountRejected(UserStatus.ACTIVE);
    }

    @Test
    void lockedAccountMustNotBeReactivated() {
        assertNonPendingAccountRejected(UserStatus.LOCKED);
    }

    @Test
    void disabledAccountMustNotBeReactivated() {
        assertNonPendingAccountRejected(UserStatus.DISABLED);
    }

    @Test
    void deletedAccountMustNotBeReactivated() {
        assertNonPendingAccountRejected(UserStatus.DELETED);
    }

    private void assertNonPendingAccountRejected(UserStatus status) {
        stubInitialLookup();
        stubUserLock();
        stubLockedTokenLookup();

        when(user.getStatus()).thenReturn(status);

        assertThrows(
                InvalidEmailVerificationTokenException.class,
                () -> service.verify(RAW_TOKEN)
        );

        verify(lockedToken, never()).consume(any(Instant.class));
        verify(user, never()).markEmailVerified();
    }
}
