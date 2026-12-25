package com.affiliateos.backend.identity.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable snapshot of an email outbox message claimed by a worker.
 *
 * The payload remains encrypted. Decryption belongs to the dispatcher
 * after the claim transaction has committed.
 */
public record ClaimedEmailOutboxMessage(
        UUID id,
        UUID aggregateId,
        String eventType,
        String recipientEmail,
        byte[] payloadCiphertext,
        byte[] payloadNonce,
        String encryptionKeyVersion,
        UUID claimToken,
        Instant leaseUntil
) {

    public ClaimedEmailOutboxMessage {
        Objects.requireNonNull(id, "ID cannot be null");
        Objects.requireNonNull(aggregateId, "Aggregate ID cannot be null");
        Objects.requireNonNull(eventType, "Event type cannot be null");
        Objects.requireNonNull(recipientEmail, "Recipient email cannot be null");
        Objects.requireNonNull(payloadCiphertext, "Payload ciphertext cannot be null");
        Objects.requireNonNull(payloadNonce, "Payload nonce cannot be null");
        Objects.requireNonNull(
                encryptionKeyVersion,
                "Encryption key version cannot be null"
        );
        Objects.requireNonNull(claimToken, "Claim token cannot be null");
        Objects.requireNonNull(leaseUntil, "Lease until cannot be null");

        payloadCiphertext = payloadCiphertext.clone();
        payloadNonce = payloadNonce.clone();
    }

    @Override
    public byte[] payloadCiphertext() {
        return payloadCiphertext.clone();
    }

    @Override
    public byte[] payloadNonce() {
        return payloadNonce.clone();
    }
}
