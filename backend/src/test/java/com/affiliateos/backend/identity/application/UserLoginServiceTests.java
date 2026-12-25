package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.platform.security.DummyPasswordHash;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.domain.UserStatus;
import com.affiliateos.backend.identity.infrastructure.RefreshSessionRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.identity.web.UserLoginRequest;
import com.affiliateos.backend.identity.web.UserLoginResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserLoginServiceTests {

    private static final String EMAIL = "login@example.com";
    private static final String RAW_PASSWORD = "Correct-Password-2026!";
    private static final String STORED_HASH = "$2a$12$stored-test-password-hash";
    private static final String DUMMY_HASH = "$2a$12$dummy-test-password-hash";

    @Mock
    private UserAccountRepository userRepository;

    @Mock
    private RefreshSessionRepository refreshSessionRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtEncoder jwtEncoder;

    @Mock
    private RefreshTokenGenerator refreshTokenGenerator;

    @Mock
    private DummyPasswordHash dummyPasswordHash;

    private UserLoginService userLoginService;

    @BeforeEach
    void setUp() {
        userLoginService = new UserLoginService(
                userRepository,
                refreshSessionRepository,
                passwordEncoder,
                jwtEncoder,
                refreshTokenGenerator,
                dummyPasswordHash
        );
    }

    @Test
    void shouldRejectUnknownEmailAndPerformPasswordVerification() {
        when(userRepository.findByEmailIgnoreCase(EMAIL))
                .thenReturn(Optional.empty());

        when(dummyPasswordHash.getHash()).thenReturn(DUMMY_HASH);
        when(passwordEncoder.matches(RAW_PASSWORD, DUMMY_HASH))
                .thenReturn(false);

        assertThrows(
                InvalidCredentialsException.class,
                () -> userLoginService.login(
                        new UserLoginRequest(EMAIL, RAW_PASSWORD)
                )
        );

        // This assertion intentionally exposes the current timing gap.
        // It will pass after Dummy Password Hash Verification is implemented.
        verify(dummyPasswordHash).getHash();
        verify(passwordEncoder).matches(RAW_PASSWORD, DUMMY_HASH);

        verifyNoInteractions(jwtEncoder, refreshSessionRepository);
        verifyNoInteractions(refreshTokenGenerator);
    }

    @Test
    void shouldRejectIncorrectPasswordForActiveUser() {
        UserAccount user = activeUser();

        when(userRepository.findByEmailIgnoreCase(EMAIL))
                .thenReturn(Optional.of(user));

        when(passwordEncoder.matches(RAW_PASSWORD, STORED_HASH))
                .thenReturn(false);

        assertThrows(
                InvalidCredentialsException.class,
                () -> userLoginService.login(
                        new UserLoginRequest(EMAIL, RAW_PASSWORD)
                )
        );

        verify(passwordEncoder).matches(RAW_PASSWORD, STORED_HASH);
        verifyNoInteractions(jwtEncoder, refreshSessionRepository);
        verifyNoInteractions(refreshTokenGenerator);
        assertNull(user.getLastLoginAt());
    }

    @Test
    void shouldRejectInactiveUsersAfterPerformingPasswordVerification() {
        for (UserStatus status : new UserStatus[]{
                UserStatus.PENDING_VERIFICATION,
                UserStatus.LOCKED,
                UserStatus.DISABLED,
                UserStatus.DELETED
        }) {
            UserAccount user = userWithStatus(status);

            when(userRepository.findByEmailIgnoreCase(EMAIL))
                    .thenReturn(Optional.of(user));

            when(passwordEncoder.matches(RAW_PASSWORD, STORED_HASH))
                    .thenReturn(true);

            assertThrows(
                    InvalidCredentialsException.class,
                    () -> userLoginService.login(
                            new UserLoginRequest(EMAIL, RAW_PASSWORD)
                    ),
                    "Status must be rejected: " + status
            );

            verify(passwordEncoder).matches(RAW_PASSWORD, STORED_HASH);
            verifyNoInteractions(jwtEncoder, refreshSessionRepository);
            verifyNoInteractions(refreshTokenGenerator);
            verifyNoInteractions(dummyPasswordHash);
            assertNull(user.getLastLoginAt());

            reset(
                    userRepository,
                    passwordEncoder,
                    jwtEncoder,
                    refreshSessionRepository,
                    refreshTokenGenerator,
                    dummyPasswordHash
            );
        }
    }

    @Test
    void shouldIssueTokensForActiveUserWithCorrectPassword() {
        UserAccount user = activeUser();

        when(userRepository.findByEmailIgnoreCase(EMAIL))
                .thenReturn(Optional.of(user));

        when(passwordEncoder.matches(RAW_PASSWORD, STORED_HASH))
                .thenReturn(true);

        when(jwtEncoder.encode(any(JwtEncoderParameters.class)))
                .thenReturn(
                        Jwt.withTokenValue("test-access-token")
                                .header("alg", "RS256")
                                .claim("test", "value")
                                .build()
                );

        when(refreshTokenGenerator.generateToken())
                .thenReturn("test-refresh-token");

        when(refreshTokenGenerator.hashToken("test-refresh-token"))
                .thenReturn("test-refresh-token-hash");

        UserLoginResponse response = userLoginService.login(
                new UserLoginRequest(EMAIL, RAW_PASSWORD)
        );

        assertNotNull(response);
        assertEquals("test-access-token", response.accessToken());
        assertEquals("test-refresh-token", response.refreshToken());
        assertEquals(user.getId(), response.userId());
        assertEquals(600, response.expiresIn());
        assertEquals(30L * 24 * 60 * 60, response.refreshExpiresIn());

        verify(passwordEncoder).matches(RAW_PASSWORD, STORED_HASH);
        verify(jwtEncoder).encode(any(JwtEncoderParameters.class));
        verify(refreshTokenGenerator).generateToken();
        verify(refreshTokenGenerator).hashToken("test-refresh-token");
        verify(refreshSessionRepository).save(any());
        verifyNoInteractions(dummyPasswordHash);

        assertNotNull(user.getLastLoginAt());
    }

    private UserAccount activeUser() {
        return userWithStatus(UserStatus.ACTIVE);
    }

    private UserAccount userWithStatus(UserStatus status) {
        UserAccount user = new UserAccount(
                EMAIL,
                "Login Test User",
                STORED_HASH
        );

        switch (status) {
            case ACTIVE -> user.markEmailVerified();
            case PENDING_VERIFICATION -> {
                // New accounts are pending by default.
            }
            case LOCKED -> {
                user.markEmailVerified();
                user.lock();
            }
            case DISABLED -> {
                user.markEmailVerified();
                user.disable();
            }
            case DELETED -> {
                user.markEmailVerified();
                user.markDeleted();
            }
        }

        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());

        return user;
    }
}
