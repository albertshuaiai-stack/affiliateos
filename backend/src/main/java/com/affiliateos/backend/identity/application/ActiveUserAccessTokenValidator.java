package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import org.springframework.stereotype.Component;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

@Component
public class ActiveUserAccessTokenValidator
        implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error INVALID_TOKEN = new OAuth2Error(
            "invalid_token",
            "The access token is not valid for the current account state.",
            null
    );

    private final UserAccountRepository userAccountRepository;

    public ActiveUserAccessTokenValidator(
            UserAccountRepository userAccountRepository
    ) {
        this.userAccountRepository = userAccountRepository;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        final UUID userId;

        try {
            userId = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
        }

        try {
            boolean activeUser = userAccountRepository.findById(userId)
                    .map(user -> user.isActive())
                    .orElse(false);

            if (!activeUser) {
                return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
            }

            return OAuth2TokenValidatorResult.success();

        } catch (RuntimeException exception) {
            // Fail closed: a database failure must never authenticate a user.
            return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
        }
    }
}
