package com.affiliateos.backend.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "email_outbox")
public class EmailOutboxMessage {

    public enum Status {
        PENDING,
        PROCESSING,
        SENT,
        FAILED,
        CANCELLED
    }

    @Id
    private UUID id;

    @Column(name = "event_type", nullable = false, length = 80)
    private String eventType;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "recipient_email", nullable = false, length = 320)
    private String recipientEmail;

    @Column(name = "payload_ciphertext")
    private byte[] payloadCiphertext;

    @Column(name = "payload_nonce")
    private byte[] payloadNonce;

    @Column(
            name = "encryption_key_version",
            nullable = false,
            length = 50
    )
    private String encryptionKeyVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private Status status = Status.PENDING;

    @Column(name = "claim_count", nullable = false)
    private int claimCount;

    @Column(name = "delivery_attempt_count", nullable = false)
    private int deliveryAttemptCount;

    @Column(name = "available_at", nullable = false)
    private Instant availableAt;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "claim_token")
    private UUID claimToken;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "last_error", length = 1000)
    private String lastError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected EmailOutboxMessage() {
    }

    public EmailOutboxMessage(
            UUID id,
            String eventType,
            UUID aggregateId,
            String recipientEmail,
            byte[] payloadCiphertext,
            byte[] payloadNonce,
            String encryptionKeyVersion
    ) {
        this.id = Objects.requireNonNull(id, "ID cannot be null");
        this.eventType = requireText(eventType, "Event type");
        this.aggregateId = Objects.requireNonNull(
                aggregateId,
                "Aggregate ID cannot be null"
        );
        this.recipientEmail = requireText(
                recipientEmail,
                "Recipient email"
        );

        this.payloadCiphertext = requireCiphertext(payloadCiphertext);
        this.payloadNonce = requireNonce(payloadNonce);

        this.encryptionKeyVersion = requireText(
                encryptionKeyVersion,
                "Encryption key version"
        );

        this.status = Status.PENDING;
        this.claimCount = 0;
        this.deliveryAttemptCount = 0;
        this.availableAt = Instant.now();
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field + " cannot be null");

        if (value.isBlank()) {
            throw new IllegalArgumentException(
                    field + " cannot be blank"
            );
        }

        return value;
    }

    private static byte[] requireCiphertext(byte[] ciphertext) {
        Objects.requireNonNull(
                ciphertext,
                "Payload ciphertext cannot be null"
        );

        if (ciphertext.length == 0) {
            throw new IllegalArgumentException(
                    "Payload ciphertext cannot be empty"
            );
        }

        return Arrays.copyOf(ciphertext, ciphertext.length);
    }

    private static byte[] requireNonce(byte[] nonce) {
        Objects.requireNonNull(nonce, "Payload nonce cannot be null");

        if (nonce.length != 12) {
            throw new IllegalArgumentException(
                    "AES-GCM nonce must contain exactly 12 bytes"
            );
        }

        return Arrays.copyOf(nonce, nonce.length);
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();

        if (createdAt == null) {
            createdAt = now;
        }

        updatedAt = now;

        if (availableAt == null) {
            availableAt = now;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public void claim(
            Instant now,
            Instant requestedLeaseUntil,
            UUID requestedClaimToken
    ) {
        Objects.requireNonNull(now, "Claim time cannot be null");
        Objects.requireNonNull(
                requestedLeaseUntil,
                "Lease expiration cannot be null"
        );
        Objects.requireNonNull(
                requestedClaimToken,
                "Claim token cannot be null"
        );

        requirePending();

        if (!requestedLeaseUntil.isAfter(now)) {
            throw new IllegalArgumentException(
                    "Lease expiration must be after claim time"
            );
        }

        if (availableAt != null && now.isBefore(availableAt)) {
            throw new IllegalStateException(
                    "Message is not available for claiming yet"
            );
        }

        status = Status.PROCESSING;
        lockedAt = now;
        leaseUntil = requestedLeaseUntil;
        claimToken = requestedClaimToken;
        claimCount++;
        sentAt = null;
        lastError = null;
    }

    public void beginDeliveryAttempt(
            Instant now,
            UUID requestedClaimToken
    ) {
        requireActiveClaim(now, requestedClaimToken);
        deliveryAttemptCount++;
    }

    public void markSent(
            Instant now,
            UUID requestedClaimToken
    ) {
        requireActiveClaim(now, requestedClaimToken);

        if (deliveryAttemptCount == 0) {
            throw new IllegalStateException(
                    "A delivery attempt is required before marking as sent"
            );
        }

        status = Status.SENT;
        sentAt = now;
        lastError = null;

        clearLease();
        clearEncryptedPayload();
    }

    public void scheduleRetry(
            Instant now,
            Instant nextAvailableAt,
            String error,
            UUID requestedClaimToken
    ) {
        requireActiveClaim(now, requestedClaimToken);

        Objects.requireNonNull(
                nextAvailableAt,
                "Next available time cannot be null"
        );

        if (nextAvailableAt.isBefore(now)) {
            throw new IllegalArgumentException(
                    "Next available time cannot be before retry time"
            );
        }

        status = Status.PENDING;
        availableAt = nextAvailableAt;
        sentAt = null;
        lastError = sanitizeError(error);

        clearLease();
    }

    public void markFailed(
            Instant now,
            String error,
            UUID requestedClaimToken
    ) {
        requireActiveClaim(now, requestedClaimToken);

        status = Status.FAILED;
        sentAt = null;
        lastError = sanitizeError(error);

        clearLease();
        clearEncryptedPayload();
    }

    public void cancel() {
        requirePending();

        status = Status.CANCELLED;
        sentAt = null;
        lastError = null;

        clearLease();
        clearEncryptedPayload();
    }

    private void requirePending() {
        if (status != Status.PENDING) {
            throw new IllegalStateException(
                    "Only a pending message can enter processing"
            );
        }
    }

    private void requireActiveClaim(
            Instant now,
            UUID requestedClaimToken
    ) {
        Objects.requireNonNull(now, "Operation time cannot be null");
        Objects.requireNonNull(
                requestedClaimToken,
                "Claim token cannot be null"
        );

        if (status != Status.PROCESSING) {
            throw new IllegalStateException(
                    "Message must be processing"
            );
        }

        if (!requestedClaimToken.equals(claimToken)) {
            throw new IllegalStateException(
                    "Claim token does not match current owner"
            );
        }

        if (leaseUntil == null || !now.isBefore(leaseUntil)) {
            throw new IllegalStateException(
                    "Processing lease has expired"
            );
        }
    }

    private void clearLease() {
        lockedAt = null;
        leaseUntil = null;
        claimToken = null;
    }

    private void clearEncryptedPayload() {
        payloadCiphertext = null;
        payloadNonce = null;
    }

    private static String sanitizeError(String error) {
        if (error == null || error.isBlank()) {
            return "Email delivery failed";
        }

        String sanitized = error
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replace('\t', ' ')
                .trim();

        if (sanitized.length() > 1000) {
            sanitized = sanitized.substring(0, 1000);
        }

        return sanitized;
    }

    public UUID getId() {
        return id;
    }

    public String getEventType() {
        return eventType;
    }

    public UUID getAggregateId() {
        return aggregateId;
    }

    public String getRecipientEmail() {
        return recipientEmail;
    }

    public byte[] getPayloadCiphertext() {
        return payloadCiphertext == null
                ? null
                : Arrays.copyOf(
                        payloadCiphertext,
                        payloadCiphertext.length
                );
    }

    public byte[] getPayloadNonce() {
        return payloadNonce == null
                ? null
                : Arrays.copyOf(payloadNonce, payloadNonce.length);
    }

    public String getEncryptionKeyVersion() {
        return encryptionKeyVersion;
    }

    public Status getStatus() {
        return status;
    }

    public int getClaimCount() {
        return claimCount;
    }

    public int getDeliveryAttemptCount() {
        return deliveryAttemptCount;
    }

    public Instant getAvailableAt() {
        return availableAt;
    }

    public Instant getLockedAt() {
        return lockedAt;
    }

    public Instant getLeaseUntil() {
        return leaseUntil;
    }

    public UUID getClaimToken() {
        return claimToken;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
