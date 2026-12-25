package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.domain.EmailVerificationToken;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.domain.UserStatus;
import com.affiliateos.backend.identity.infrastructure.EmailVerificationTokenRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class EmailVerificationService {

    private final UserAccountRepository userRepository;
    private final EmailVerificationTokenRepository tokenRepository;
    private final EmailVerificationTokenGenerator tokenGenerator;

    public EmailVerificationService(
            UserAccountRepository userRepository,
            EmailVerificationTokenRepository tokenRepository,
            EmailVerificationTokenGenerator tokenGenerator
    ) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.tokenGenerator = tokenGenerator;
    }

    @Transactional
    public void verify(String rawToken) {

        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidEmailVerificationTokenException();
        }

        String tokenHash = tokenGenerator.hashToken(rawToken);

        // Initial lookup is only used to discover the owning user ID.
        EmailVerificationToken candidateToken =
                tokenRepository.findByTokenHash(tokenHash)
                        .orElseThrow(
                                InvalidEmailVerificationTokenException::new
                        );

        UUID discoveredUserId = candidateToken.getUser().getId();

        if (discoveredUserId == null) {
            throw new InvalidEmailVerificationTokenException();
        }

        // Lock order: User first, then verification token.
        UserAccount user = userRepository
                .findByIdForUpdate(discoveredUserId)
                .orElseThrow(
                        InvalidEmailVerificationTokenException::new
                );

        // Reload and lock the token after acquiring the user lock.
        EmailVerificationToken lockedToken =
                tokenRepository.findByTokenHashForUpdate(tokenHash)
                        .orElseThrow(
                                InvalidEmailVerificationTokenException::new
                        );

        // Ensure the locked token still belongs to the discovered user.
        UUID lockedTokenUserId = lockedToken.getUser().getId();

        if (!Objects.equals(discoveredUserId, lockedTokenUserId)) {
            throw new InvalidEmailVerificationTokenException();
        }

        // Never allow verification to reactivate a non-pending account.
        if (user.getStatus() != UserStatus.PENDING_VERIFICATION) {
            throw new InvalidEmailVerificationTokenException();
        }

        Instant now = Instant.now();

        if (!lockedToken.isUsableAt(now)) {
            throw new InvalidEmailVerificationTokenException();
        }

        // Both changes participate in the same database transaction.
        lockedToken.consume(now);
        user.markEmailVerified();
    }
}
