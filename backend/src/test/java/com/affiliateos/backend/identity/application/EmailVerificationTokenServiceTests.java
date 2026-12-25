package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.domain.EmailVerificationToken;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.domain.UserStatus;
import com.affiliateos.backend.identity.infrastructure.EmailVerificationTokenRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailVerificationTokenServiceTests {

    private static final UUID USER_ID = UUID.randomUUID();

    private static final String RAW_TOKEN =
            "test-email-verification-token";

    private static final String TOKEN_HASH =
            "a".repeat(64);

    private static final Duration TOKEN_TTL =
            Duration.ofHours(2);

    @Mock
    private UserAccountRepository userRepository;

    @Mock
    private EmailVerificationTokenRepository tokenRepository;

    @Mock
    private EmailVerificationTokenGenerator tokenGenerator;

    private EmailVerificationProperties properties;

    private EmailVerificationTokenService service;

    @BeforeEach
    void setUp() {
        properties = new EmailVerificationProperties();
        properties.setTokenTtl(TOKEN_TTL);

        service = new EmailVerificationTokenService(
                userRepository,
                tokenRepository,
                tokenGenerator,
                properties
        );
    }

    @Test
    void shouldCreateAndPersistTokenForPendingUser() {

        UserAccount initialUser = pendingUser();
        UserAccount reloadedUser = pendingUser();

        when(userRepository.findByIdForUpdate(USER_ID))
                .thenReturn(
                        Optional.of(initialUser),
                        Optional.of(reloadedUser)
                );

        when(tokenGenerator.generateToken())
                .thenReturn(RAW_TOKEN);

        when(tokenGenerator.hashToken(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);

        String returnedToken = service.createTokenForUser(USER_ID);

        assertEquals(RAW_TOKEN, returnedToken);

        ArgumentCaptor<EmailVerificationToken> tokenCaptor =
                ArgumentCaptor.forClass(EmailVerificationToken.class);

        verify(tokenRepository).saveAndFlush(tokenCaptor.capture());

        EmailVerificationToken savedToken = tokenCaptor.getValue();

        assertEquals(reloadedUser, savedToken.getUser());
        assertEquals(TOKEN_HASH, savedToken.getTokenHash());
        assertNotNull(savedToken.getCreatedAt());
        assertNotNull(savedToken.getExpiresAt());
        assertTrue(savedToken.getExpiresAt().isAfter(savedToken.getCreatedAt()));

        Duration actualTtl = Duration.between(
                savedToken.getCreatedAt(),
                savedToken.getExpiresAt()
        );

        assertTrue(
                actualTtl.compareTo(TOKEN_TTL) <= 0
                        && actualTtl.compareTo(
                                TOKEN_TTL.minusSeconds(1)
                        ) > 0,
                "Persisted token TTL must be approximately two hours"
        );

        verify(tokenGenerator).generateToken();
        verify(tokenGenerator).hashToken(RAW_TOKEN);
    }

    @Test
    void shouldLockUserRevokeOutstandingTokensAndReloadUserInOrder() {

        UserAccount initialUser = pendingUser();
        UserAccount reloadedUser = pendingUser();

        when(userRepository.findByIdForUpdate(USER_ID))
                .thenReturn(
                        Optional.of(initialUser),
                        Optional.of(reloadedUser)
                );

        when(tokenGenerator.generateToken())
                .thenReturn(RAW_TOKEN);

        when(tokenGenerator.hashToken(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);

        service.createTokenForUser(USER_ID);

        InOrder inOrder = inOrder(
                userRepository,
                tokenRepository
        );

        inOrder.verify(userRepository)
                .findByIdForUpdate(USER_ID);

        inOrder.verify(tokenRepository)
                .revokeOutstandingTokens(
                        org.mockito.ArgumentMatchers.eq(USER_ID),
                        org.mockito.ArgumentMatchers.any(Instant.class)
                );

        inOrder.verify(userRepository)
                .findByIdForUpdate(USER_ID);

        verify(tokenRepository).saveAndFlush(
                org.mockito.ArgumentMatchers.any(EmailVerificationToken.class)
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = UserStatus.class,
            names = {
                    "ACTIVE",
                    "LOCKED",
                    "DISABLED",
                    "DELETED"
            }
    )
    void shouldRejectTokenCreationForNonPendingUser(
            UserStatus status
    ) {

        UserAccount user = org.mockito.Mockito.mock(UserAccount.class);

        when(user.getStatus()).thenReturn(status);

        when(userRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.of(user));

        assertThrows(
                IllegalStateException.class,
                () -> service.createTokenForUser(USER_ID)
        );

        verify(userRepository).findByIdForUpdate(USER_ID);

        verify(tokenRepository, never())
                .revokeOutstandingTokens(
                        org.mockito.ArgumentMatchers.any(UUID.class),
                        org.mockito.ArgumentMatchers.any(Instant.class)
                );

        verify(tokenRepository, never())
                .saveAndFlush(
                        org.mockito.ArgumentMatchers.any()
                );

        verifyNoInteractions(tokenGenerator);
    }

    @Test
    void shouldRejectTokenCreationWhenUserDoesNotExist() {

        when(userRepository.findByIdForUpdate(USER_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.createTokenForUser(USER_ID)
        );

        verify(userRepository).findByIdForUpdate(USER_ID);

        verifyNoInteractions(tokenRepository);
        verifyNoInteractions(tokenGenerator);
    }

    @Test
    void shouldRejectCreationIfUserIsNoLongerPendingAfterReload() {

        UserAccount initialUser = pendingUser();

        UserAccount reloadedUser =
                org.mockito.Mockito.mock(UserAccount.class);

        when(reloadedUser.getStatus())
                .thenReturn(UserStatus.LOCKED);

        when(userRepository.findByIdForUpdate(USER_ID))
                .thenReturn(
                        Optional.of(initialUser),
                        Optional.of(reloadedUser)
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.createTokenForUser(USER_ID)
        );

        verify(tokenRepository).revokeOutstandingTokens(
                org.mockito.ArgumentMatchers.eq(USER_ID),
                org.mockito.ArgumentMatchers.any(Instant.class)
        );

        verify(tokenRepository, never())
                .saveAndFlush(
                        org.mockito.ArgumentMatchers.any()
                );

        verifyNoInteractions(tokenGenerator);
    }

    private UserAccount pendingUser() {
        UserAccount user = org.mockito.Mockito.mock(UserAccount.class);

        when(user.getStatus())
                .thenReturn(UserStatus.PENDING_VERIFICATION);

        return user;
    }
}
