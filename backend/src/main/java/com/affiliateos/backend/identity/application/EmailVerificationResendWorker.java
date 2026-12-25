package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.domain.EmailOutboxMessage;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.domain.UserStatus;
import com.affiliateos.backend.identity.infrastructure.EmailOutboxRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class EmailVerificationResendWorker {

    private static final String EMAIL_VERIFICATION_EVENT_TYPE =
            "EMAIL_VERIFICATION_REQUESTED";

    private final UserAccountRepository userRepository;
    private final EmailVerificationTokenService verificationTokenService;
    private final EmailOutboxRepository emailOutboxRepository;
    private final EmailOutboxPayloadEncryptor payloadEncryptor;
    private final JsonMapper jsonMapper;

    public EmailVerificationResendWorker(
            UserAccountRepository userRepository,
            EmailVerificationTokenService verificationTokenService,
            EmailOutboxRepository emailOutboxRepository,
            EmailOutboxPayloadEncryptor payloadEncryptor,
            JsonMapper jsonMapper
    ) {
        this.userRepository = userRepository;
        this.verificationTokenService = verificationTokenService;
        this.emailOutboxRepository = emailOutboxRepository;
        this.payloadEncryptor = payloadEncryptor;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public void resendForPendingAccount(String email) {

        String normalizedEmail = normalizeEmail(email);

        /*
         * Lock order:
         * UserAccount first, then EmailVerificationToken operations.
         */
        UserAccount user = userRepository
                .findByEmailForUpdate(normalizedEmail)
                .orElse(null);

        if (user == null) {
            return;
        }

        if (user.getStatus() != UserStatus.PENDING_VERIFICATION) {
            return;
        }

        UUID userId = user.getId();

        /*
         * The injected Spring service joins this transaction.
         * It rechecks the account state and preserves the existing
         * token revocation, hashing and persistence rules.
         */
        String rawToken = verificationTokenService.createTokenForUser(
                userId
        );

        UUID outboxId = UUID.randomUUID();

        byte[] plaintext = jsonMapper.writeValueAsBytes(
                Map.of(
                        "schemaVersion", 1,
                        "userId", userId.toString(),
                        "verificationToken", rawToken
                )
        );

        try {
            EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                    payloadEncryptor.encrypt(
                            outboxId,
                            userId,
                            plaintext
                    );

            EmailOutboxMessage outboxMessage = new EmailOutboxMessage(
                    outboxId,
                    EMAIL_VERIFICATION_EVENT_TYPE,
                    userId,
                    normalizedEmail,
                    encrypted.ciphertext(),
                    encrypted.nonce(),
                    encrypted.keyVersion()
            );

            emailOutboxRepository.saveAndFlush(outboxMessage);

        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "Email cannot be null or blank."
            );
        }

        return email.trim().toLowerCase(Locale.ROOT);
    }
}
