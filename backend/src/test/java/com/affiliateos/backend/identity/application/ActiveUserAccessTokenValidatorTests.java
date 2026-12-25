package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActiveUserAccessTokenValidatorTests {

    private static final UUID USER_ID =
            UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    @Mock
    private UserAccountRepository userAccountRepository;

    @Mock
    private UserAccount userAccount;

    private ActiveUserAccessTokenValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ActiveUserAccessTokenValidator(
                userAccountRepository
        );
    }

    @Test
    void shouldAcceptValidSubjectWhenUserIsActive() {
        when(userAccountRepository.findById(USER_ID))
                .thenReturn(Optional.of(userAccount));
        when(userAccount.isActive()).thenReturn(true);

        OAuth2TokenValidatorResult result =
                validator.validate(createJwt(USER_ID.toString()));

        assertFalse(result.hasErrors());
        verify(userAccountRepository).findById(USER_ID);
        verify(userAccount).isActive();
    }

    @Test
    void shouldRejectMissingSubject() {
        OAuth2TokenValidatorResult result =
                validator.validate(createJwtWithoutSubject());

        assertTrue(result.hasErrors());
        verifyNoInteractions(userAccountRepository);
    }

    @Test
    void shouldRejectBlankSubject() {
        OAuth2TokenValidatorResult result =
                validator.validate(createJwt(""));

        assertTrue(result.hasErrors());
        verifyNoInteractions(userAccountRepository);
    }

    @Test
    void shouldRejectMalformedSubject() {
        OAuth2TokenValidatorResult result =
                validator.validate(createJwt("not-a-valid-uuid"));

        assertTrue(result.hasErrors());
        verifyNoInteractions(userAccountRepository);
    }

    @Test
    void shouldRejectUnknownUser() {
        when(userAccountRepository.findById(USER_ID))
                .thenReturn(Optional.empty());

        OAuth2TokenValidatorResult result =
                validator.validate(createJwt(USER_ID.toString()));

        assertTrue(result.hasErrors());
        verify(userAccountRepository).findById(USER_ID);
    }

    @Test
    void shouldRejectInactiveUser() {
        when(userAccountRepository.findById(USER_ID))
                .thenReturn(Optional.of(userAccount));
        when(userAccount.isActive()).thenReturn(false);

        OAuth2TokenValidatorResult result =
                validator.validate(createJwt(USER_ID.toString()));

        assertTrue(result.hasErrors());
        verify(userAccountRepository).findById(USER_ID);
        verify(userAccount).isActive();
    }

    @Test
    void shouldRejectTokenWhenRepositoryThrowsException() {
        when(userAccountRepository.findById(USER_ID))
                .thenThrow(new IllegalStateException(
                        "Simulated database failure"
                ));

        OAuth2TokenValidatorResult result =
                validator.validate(createJwt(USER_ID.toString()));

        assertTrue(result.hasErrors());
        verify(userAccountRepository).findById(USER_ID);
    }

    private static Jwt createJwt(String subject) {
        return Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(subject)
                .issuedAt(Instant.parse("2026-12-20T12:00:00Z"))
                .expiresAt(Instant.parse("2026-12-20T12:10:00Z"))
                .build();
    }

    private static Jwt createJwtWithoutSubject() {
        return Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .issuedAt(Instant.parse("2026-12-20T12:00:00Z"))
                .expiresAt(Instant.parse("2026-12-20T12:10:00Z"))
                .build();
    }
}
