package com.affiliateos.backend.identity.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EmailOutboxMessageTests {

    private EmailOutboxMessage newMessage() {
        return new EmailOutboxMessage(
                UUID.randomUUID(),
                "EMAIL_VERIFICATION",
                UUID.randomUUID(),
                "outbox@example.com",
                new byte[]{1, 2, 3},
                new byte[12],
                "key-v1"
        );
    }

    private Instant claimTime() {
        return Instant.now().plusSeconds(1);
    }

    private UUID claimToken() {
        return UUID.randomUUID();
    }

    @Test
    void newMessageMustStartPendingWithZeroCounters() {
        EmailOutboxMessage message = newMessage();

        assertEquals(EmailOutboxMessage.Status.PENDING, message.getStatus());
        assertEquals(0, message.getClaimCount());
        assertEquals(0, message.getDeliveryAttemptCount());
        assertNull(message.getLockedAt());
        assertNull(message.getLeaseUntil());
        assertNull(message.getClaimToken());
        assertNotNull(message.getPayloadCiphertext());
        assertNotNull(message.getPayloadNonce());
    }

    @Test
    void claimMustEnterProcessingAndIncrementOnlyClaimCount() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();
        Instant leaseUntil = now.plusSeconds(30);
        UUID token = claimToken();

        message.claim(now, leaseUntil, token);

        assertEquals(EmailOutboxMessage.Status.PROCESSING, message.getStatus());
        assertEquals(1, message.getClaimCount());
        assertEquals(0, message.getDeliveryAttemptCount());
        assertEquals(now, message.getLockedAt());
        assertEquals(leaseUntil, message.getLeaseUntil());
        assertEquals(token, message.getClaimToken());
    }

    @Test
    void claimMustRejectInvalidLease() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();

        assertThrows(
                IllegalArgumentException.class,
                () -> message.claim(now, now, claimToken())
        );

        assertEquals(EmailOutboxMessage.Status.PENDING, message.getStatus());
        assertEquals(0, message.getClaimCount());
    }

    @Test
    void claimMustRejectNullClaimToken() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();

        assertThrows(
                NullPointerException.class,
                () -> message.claim(now, now.plusSeconds(30), null)
        );

        assertEquals(EmailOutboxMessage.Status.PENDING, message.getStatus());
    }

    @Test
    void messageMustNotBeClaimedTwiceWithoutReturningToPending() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();

        message.claim(now, now.plusSeconds(30), claimToken());

        assertThrows(
                IllegalStateException.class,
                () -> message.claim(
                        now.plusSeconds(1),
                        now.plusSeconds(31),
                        claimToken()
                )
        );

        assertEquals(1, message.getClaimCount());
    }

    @Test
    void deliveryAttemptMustRequireCurrentClaimAndValidLease() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();
        UUID token = claimToken();

        message.claim(now, now.plusSeconds(30), token);
        message.beginDeliveryAttempt(now.plusSeconds(1), token);

        assertEquals(1, message.getClaimCount());
        assertEquals(1, message.getDeliveryAttemptCount());
    }

    @Test
    void deliveryAttemptMustRejectWrongClaimToken() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();

        message.claim(now, now.plusSeconds(30), claimToken());

        assertThrows(
                IllegalStateException.class,
                () -> message.beginDeliveryAttempt(
                        now.plusSeconds(1),
                        claimToken()
                )
        );

        assertEquals(0, message.getDeliveryAttemptCount());
    }

    @Test
    void expiredLeaseMustRejectDeliveryAttempt() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();
        UUID token = claimToken();

        message.claim(now, now.plusSeconds(30), token);

        assertThrows(
                IllegalStateException.class,
                () -> message.beginDeliveryAttempt(
                        now.plusSeconds(30),
                        token
                )
        );

        assertEquals(0, message.getDeliveryAttemptCount());
    }

    @Test
    void markSentMustRequireCurrentClaimAndClearPayloadAndLease() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();
        UUID token = claimToken();

        message.claim(now, now.plusSeconds(30), token);
        message.beginDeliveryAttempt(now.plusSeconds(1), token);
        Instant sentAt = now.plusSeconds(2);

        message.markSent(sentAt, token);

        assertEquals(EmailOutboxMessage.Status.SENT, message.getStatus());
        assertEquals(sentAt, message.getSentAt());
        assertNull(message.getPayloadCiphertext());
        assertNull(message.getPayloadNonce());
        assertNull(message.getLockedAt());
        assertNull(message.getLeaseUntil());
        assertNull(message.getClaimToken());
    }

    @Test
    void expiredWorkerMustNotMarkMessageAsSent() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();
        UUID token = claimToken();

        message.claim(now, now.plusSeconds(30), token);

        assertThrows(
                IllegalStateException.class,
                () -> message.markSent(now.plusSeconds(30), token)
        );

        assertEquals(EmailOutboxMessage.Status.PROCESSING, message.getStatus());
    }

    @Test
    void scheduleRetryMustReturnToPendingAndPreservePayload() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();
        UUID token = claimToken();
        byte[] originalCiphertext = message.getPayloadCiphertext();

        message.claim(now, now.plusSeconds(30), token);

        Instant retryAt = now.plusSeconds(60);
        message.scheduleRetry(
                now.plusSeconds(1),
                retryAt,
                "Temporary provider failure",
                token
        );

        assertEquals(EmailOutboxMessage.Status.PENDING, message.getStatus());
        assertEquals(retryAt, message.getAvailableAt());
        assertArrayEquals(originalCiphertext, message.getPayloadCiphertext());
        assertNull(message.getLockedAt());
        assertNull(message.getLeaseUntil());
        assertNull(message.getClaimToken());
        assertEquals(1, message.getClaimCount());
        assertEquals(0, message.getDeliveryAttemptCount());
    }

    @Test
    void markFailedMustClearPayloadAndLease() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();
        UUID token = claimToken();

        message.claim(now, now.plusSeconds(30), token);

        message.markFailed(
                now.plusSeconds(1),
                "Permanent provider failure",
                token
        );

        assertEquals(EmailOutboxMessage.Status.FAILED, message.getStatus());
        assertNull(message.getPayloadCiphertext());
        assertNull(message.getPayloadNonce());
        assertNull(message.getLockedAt());
        assertNull(message.getLeaseUntil());
        assertNull(message.getClaimToken());
    }

    @Test
    void cancelMustClearPendingPayload() {
        EmailOutboxMessage message = newMessage();

        message.cancel();

        assertEquals(EmailOutboxMessage.Status.CANCELLED, message.getStatus());
        assertNull(message.getPayloadCiphertext());
        assertNull(message.getPayloadNonce());
        assertNull(message.getLockedAt());
        assertNull(message.getLeaseUntil());
        assertNull(message.getClaimToken());
    }

    @Test
    void processingMessageMustNotBeCancelled() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();

        message.claim(now, now.plusSeconds(30), claimToken());

        assertThrows(IllegalStateException.class, message::cancel);

        assertEquals(EmailOutboxMessage.Status.PROCESSING, message.getStatus());
        assertNotNull(message.getPayloadCiphertext());
    }

    @Test
    void terminalMessageMustNotBeClaimedAgain() {
        EmailOutboxMessage message = newMessage();
        Instant now = claimTime();

        message.claim(now, now.plusSeconds(30), claimToken());
        message.markFailed(
                now.plusSeconds(1),
                "Permanent failure",
                message.getClaimToken()
        );

        assertThrows(
                IllegalStateException.class,
                () -> message.claim(
                        now.plusSeconds(2),
                        now.plusSeconds(32),
                        claimToken()
                )
        );

        assertEquals(EmailOutboxMessage.Status.FAILED, message.getStatus());
    }
}
