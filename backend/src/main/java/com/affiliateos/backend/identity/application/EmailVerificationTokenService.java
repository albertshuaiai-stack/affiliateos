package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.domain.EmailVerificationToken;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.domain.UserStatus;
import com.affiliateos.backend.identity.infrastructure.EmailVerificationTokenRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class EmailVerificationTokenService {

    private final UserAccountRepository userRepository;
    private final EmailVerificationTokenRepository tokenRepository;
    private final EmailVerificationTokenGenerator tokenGenerator;
    private final EmailVerificationProperties properties;

    public EmailVerificationTokenService(
            UserAccountRepository userRepository,
            EmailVerificationTokenRepository tokenRepository,
            EmailVerificationTokenGenerator tokenGenerator,
            EmailVerificationProperties properties
    ) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.tokenGenerator = tokenGenerator;
        this.properties = properties;
    }

    @Transactional
    public String createTokenForUser(UUID userId) {

        // Lock order: User first, then token operations.
        UserAccount user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "User account does not exist."
                ));

        if (user.getStatus() != UserStatus.PENDING_VERIFICATION) {
            throw new IllegalStateException(
                    "Email verification token can only be created "
                            + "for a pending-verification account."
            );
        }

        // Revoke all outstanding tokens, including expired tokens.
        // This is required by the partial unique database index.
        tokenRepository.revokeOutstandingTokens(
                userId,
                Instant.now()
        );

        // The bulk update clears the JPA persistence context.
        // Reload the user while retaining the database transaction lock.
        user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalStateException(
                        "User account disappeared during token creation."
                ));

        if (user.getStatus() != UserStatus.PENDING_VERIFICATION) {
            throw new IllegalStateException(
                    "User account is no longer pending verification."
            );
        }

        String rawToken = tokenGenerator.generateToken();
        String tokenHash = tokenGenerator.hashToken(rawToken);

        Instant expiresAt = Instant.now().plus(
                properties.getTokenTtl()
        );

        EmailVerificationToken token = new EmailVerificationToken(
                user,
                tokenHash,
                expiresAt
        );

        // Flush inside the transaction so database constraint violations
        // are detected before returning the raw token.
        tokenRepository.saveAndFlush(token);

        // The raw token is returned only to the caller.
        // It is never persisted or logged by this service.
        return rawToken;
    }
}
