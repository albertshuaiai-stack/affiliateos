package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailOutboxDispatcherTests {

    private static final Instant NOW =
            Instant.parse("2026-12-21T03:00:00Z");

    private static final UUID USER_ID =
            UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    private static final UUID OUTBOX_ID =
            UUID.fromString("223e4567-e89b-12d3-a456-426614174000");

    private static final UUID CLAIM_TOKEN =
            UUID.fromString("323e4567-e89b-12d3-a456-426614174000");

    private static final String RAW_TOKEN =
            "test-verification-token";

    private static final String KEY =
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private static final String KEY_VERSION = "test-key-v1";

    private static final String EVENT_TYPE =
            "EMAIL_VERIFICATION_REQUESTED";

    @Mock
    private EmailOutboxClaimService claimService;

    @Mock
    private EmailOutboxDeliveryAttemptService deliveryAttemptService;

    @Mock
    private EmailOutboxDeliveryTransitionService transitionService;

    private EmailOutboxPayloadEncryptor payloadEncryptor;
    private EmailVerificationPayloadDecoder payloadDecoder;
    private EmailVerificationEmailComposer emailComposer;
    private EmailOutboxRetryPolicy retryPolicy;
    private EmailOutboxDispatcherProperties dispatcherProperties;
    private FakeEmailProvider emailProvider;
    private EmailOutboxDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        payloadEncryptor = new EmailOutboxPayloadEncryptor(
                KEY,
                KEY_VERSION
        );

        payloadDecoder = new EmailVerificationPayloadDecoder();

        EmailVerificationProperties verificationProperties =
                new EmailVerificationProperties();

        verificationProperties.setVerificationPageUrl(
                "https://affiliateos.example/verify-email"
        );

        emailComposer = new EmailVerificationEmailComposer(
                verificationProperties
        );

        EmailOutboxRetryProperties retryProperties =
                new EmailOutboxRetryProperties();

        retryPolicy = new EmailOutboxRetryPolicy(retryProperties);

        dispatcherProperties = new EmailOutboxDispatcherProperties();

        emailProvider = new FakeEmailProvider();

        dispatcher = createDispatcher(
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void shouldMarkMessageSentAfterProviderSuccess() {
        ClaimedEmailOutboxMessage message = createMessage(
                EVENT_TYPE,
                validPayload()
        );

        stubClaimedMessages(message);
        when(deliveryAttemptService.beginDeliveryAttempt(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW
        )).thenReturn(java.util.OptionalInt.of(1));

        when(transitionService.markSent(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW
        )).thenReturn(true);

        emailProvider.enqueue(
                EmailDeliveryResult.success()
        );

        EmailOutboxDispatcher.DispatchSummary summary =
                dispatcher.dispatchOnce();

        assertEquals(1, summary.claimed());
        assertEquals(1, summary.sent());
        assertEquals(0, summary.retryScheduled());
        assertEquals(0, summary.failed());
        assertEquals(0, summary.skipped());

        assertEquals(1, emailProvider.sentMessages().size());

        EmailMessage sentMessage = emailProvider.sentMessages().getFirst();

        assertEquals("user@example.com", sentMessage.recipient());
        assertEquals("Verify your email address", sentMessage.subject());
        org.junit.jupiter.api.Assertions.assertTrue(
                sentMessage.textBody().contains(
                        "https://affiliateos.example/verify-email#token="
                                + RAW_TOKEN
                )
        );

        verify(transitionService).markSent(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW
        );
    }

    @Test
    void shouldScheduleRetryAfterTransientProviderFailure() {
        ClaimedEmailOutboxMessage message = createMessage(
                EVENT_TYPE,
                validPayload()
        );

        stubClaimedMessages(message);
        when(deliveryAttemptService.beginDeliveryAttempt(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW
        )).thenReturn(java.util.OptionalInt.of(1));

        when(transitionService.scheduleRetry(
                eq(OUTBOX_ID),
                eq(CLAIM_TOKEN),
                eq(NOW),
                eq(NOW.plusSeconds(30)),
                eq("PROVIDER_TEMPORARY_UNAVAILABLE")
        )).thenReturn(true);

        emailProvider.enqueue(
                EmailDeliveryResult.transientFailure(
                        "PROVIDER_TEMPORARY_UNAVAILABLE"
                )
        );

        EmailOutboxDispatcher.DispatchSummary summary =
                dispatcher.dispatchOnce();

        assertEquals(1, summary.claimed());
        assertEquals(0, summary.sent());
        assertEquals(1, summary.retryScheduled());
        assertEquals(0, summary.failed());
        assertEquals(0, summary.skipped());

        verify(transitionService).scheduleRetry(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                NOW.plusSeconds(30),
                "PROVIDER_TEMPORARY_UNAVAILABLE"
        );
    }

    @Test
    void shouldMarkMessageFailedWhenMaximumAttemptsReached() {
        ClaimedEmailOutboxMessage message = createMessage(
                EVENT_TYPE,
                validPayload()
        );

        stubClaimedMessages(message);
        when(deliveryAttemptService.beginDeliveryAttempt(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW
        )).thenReturn(java.util.OptionalInt.of(5));

        when(transitionService.markFailed(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                "PROVIDER_TEMPORARY_UNAVAILABLE"
        )).thenReturn(true);

        emailProvider.enqueue(
                EmailDeliveryResult.transientFailure(
                        "PROVIDER_TEMPORARY_UNAVAILABLE"
                )
        );

        EmailOutboxDispatcher.DispatchSummary summary =
                dispatcher.dispatchOnce();

        assertEquals(1, summary.failed());
        assertEquals(0, summary.retryScheduled());

        verify(transitionService).markFailed(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                "PROVIDER_TEMPORARY_UNAVAILABLE"
        );

        verify(transitionService, never()).scheduleRetry(
                any(),
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldMarkMessageFailedAfterPermanentProviderFailure() {
        ClaimedEmailOutboxMessage message = createMessage(
                EVENT_TYPE,
                validPayload()
        );

        stubClaimedMessages(message);
        when(deliveryAttemptService.beginDeliveryAttempt(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW
        )).thenReturn(java.util.OptionalInt.of(1));

        when(transitionService.markFailed(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                "RECIPIENT_REJECTED"
        )).thenReturn(true);

        emailProvider.enqueue(
                EmailDeliveryResult.permanentFailure(
                        "RECIPIENT_REJECTED"
                )
        );

        EmailOutboxDispatcher.DispatchSummary summary =
                dispatcher.dispatchOnce();

        assertEquals(1, summary.failed());

        verify(transitionService).markFailed(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                "RECIPIENT_REJECTED"
        );

        verify(transitionService, never()).scheduleRetry(
                any(),
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldTreatProviderExceptionAsTransientFailure() {
        ClaimedEmailOutboxMessage message = createMessage(
                EVENT_TYPE,
                validPayload()
        );

        stubClaimedMessages(message);
        when(deliveryAttemptService.beginDeliveryAttempt(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW
        )).thenReturn(java.util.OptionalInt.of(1));

        when(transitionService.scheduleRetry(
                eq(OUTBOX_ID),
                eq(CLAIM_TOKEN),
                eq(NOW),
                eq(NOW.plusSeconds(30)),
                eq("EMAIL_PROVIDER_ERROR")
        )).thenReturn(true);

        emailProvider.setException(
                new IllegalStateException("Sensitive provider detail")
        );

        EmailOutboxDispatcher.DispatchSummary summary =
                dispatcher.dispatchOnce();

        assertEquals(1, summary.retryScheduled());

        verify(transitionService).scheduleRetry(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                NOW.plusSeconds(30),
                "EMAIL_PROVIDER_ERROR"
        );
    }

    @Test
    void shouldSkipProviderWhenClaimIsNoLongerValid() {
        ClaimedEmailOutboxMessage message = createMessage(
                EVENT_TYPE,
                validPayload()
        );

        stubClaimedMessages(message);
        when(deliveryAttemptService.beginDeliveryAttempt(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW
        )).thenReturn(java.util.OptionalInt.empty());

        EmailOutboxDispatcher.DispatchSummary summary =
                dispatcher.dispatchOnce();

        assertEquals(1, summary.claimed());
        assertEquals(1, summary.skipped());
        assertEquals(0, summary.sent());

        assertEquals(0, emailProvider.sentMessages().size());
        verifyNoInteractions(transitionService);
    }

    @Test
    void shouldFailUnsupportedEventWithoutCallingProvider() {
        ClaimedEmailOutboxMessage message = createMessage(
                "UNKNOWN_EVENT",
                validPayload()
        );

        stubClaimedMessages(message);

        when(transitionService.markFailed(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                "UNSUPPORTED_EVENT_TYPE"
        )).thenReturn(true);

        EmailOutboxDispatcher.DispatchSummary summary =
                dispatcher.dispatchOnce();

        assertEquals(1, summary.failed());

        assertEquals(0, emailProvider.sentMessages().size());

        verify(transitionService).markFailed(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                "UNSUPPORTED_EVENT_TYPE"
        );

        verifyNoInteractions(deliveryAttemptService);
    }

    @Test
    void shouldFailMalformedPayloadWithoutCallingProvider() {
        ClaimedEmailOutboxMessage message = createMessage(
                EVENT_TYPE,
                "{invalid-json"
        );

        stubClaimedMessages(message);

        when(transitionService.markFailed(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                "PAYLOAD_PROCESSING_FAILED"
        )).thenReturn(true);

        EmailOutboxDispatcher.DispatchSummary summary =
                dispatcher.dispatchOnce();

        assertEquals(1, summary.failed());
        assertEquals(0, emailProvider.sentMessages().size());

        verify(transitionService).markFailed(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW,
                "PAYLOAD_PROCESSING_FAILED"
        );

        verifyNoInteractions(deliveryAttemptService);
    }

    @Test
    void shouldContinueProcessingOtherMessagesAfterProviderFailure() {
        UUID secondOutboxId =
                UUID.fromString("423e4567-e89b-12d3-a456-426614174000");

        UUID secondClaimToken =
                UUID.fromString("523e4567-e89b-12d3-a456-426614174000");

        ClaimedEmailOutboxMessage first = createMessage(
                OUTBOX_ID,
                CLAIM_TOKEN,
                EVENT_TYPE,
                validPayload()
        );

        ClaimedEmailOutboxMessage second = createMessage(
                secondOutboxId,
                secondClaimToken,
                EVENT_TYPE,
                validPayload()
        );

        when(claimService.claimAvailable(
                1,
                NOW,
                NOW.plus(Duration.ofMinutes(2))
        )).thenReturn(
                List.of(first),
                List.of(second),
                List.of()
        );

        when(deliveryAttemptService.beginDeliveryAttempt(
                OUTBOX_ID,
                CLAIM_TOKEN,
                NOW
        )).thenReturn(java.util.OptionalInt.of(1));

        when(deliveryAttemptService.beginDeliveryAttempt(
                secondOutboxId,
                secondClaimToken,
                NOW
        )).thenReturn(java.util.OptionalInt.of(1));

        when(transitionService.scheduleRetry(
                eq(OUTBOX_ID),
                eq(CLAIM_TOKEN),
                eq(NOW),
                eq(NOW.plusSeconds(30)),
                eq("FIRST_PROVIDER_FAILURE")
        )).thenReturn(true);

        when(transitionService.markSent(
                secondOutboxId,
                secondClaimToken,
                NOW
        )).thenReturn(true);

        emailProvider.enqueue(
                EmailDeliveryResult.transientFailure(
                        "FIRST_PROVIDER_FAILURE"
                )
        );

        emailProvider.enqueue(
                EmailDeliveryResult.success()
        );

        EmailOutboxDispatcher.DispatchSummary summary =
                dispatcher.dispatchOnce();

        assertEquals(2, summary.claimed());
        assertEquals(1, summary.retryScheduled());
        assertEquals(1, summary.sent());
        assertEquals(0, summary.failed());
        assertEquals(0, summary.skipped());

        assertEquals(2, emailProvider.sentMessages().size());
    }

    @Test
    void shouldRecalculateLeaseForEachMessageAndRespectBatchLimit() {
        UUID secondOutboxId =
                UUID.fromString("623e4567-e89b-12d3-a456-426614174000");
        UUID secondClaimToken =
                UUID.fromString("723e4567-e89b-12d3-a456-426614174000");

        ClaimedEmailOutboxMessage first = createMessage(
                OUTBOX_ID, CLAIM_TOKEN, EVENT_TYPE, validPayload()
        );
        ClaimedEmailOutboxMessage second = createMessage(
                secondOutboxId, secondClaimToken, EVENT_TYPE, validPayload()
        );

        dispatcherProperties.setBatchSize(2);

        java.util.concurrent.atomic.AtomicInteger clockReads =
                new java.util.concurrent.atomic.AtomicInteger();

        Clock advancingClock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return NOW.plusSeconds(clockReads.getAndIncrement());
            }
        };

        EmailOutboxDispatcher advancingDispatcher =
                createDispatcher(advancingClock);

        when(claimService.claimAvailable(
                1, NOW, NOW.plus(Duration.ofMinutes(2))
        )).thenReturn(List.of(first));

        when(claimService.claimAvailable(
                1,
                NOW.plusSeconds(3),
                NOW.plusSeconds(3).plus(Duration.ofMinutes(2))
        )).thenReturn(List.of(second));

        when(deliveryAttemptService.beginDeliveryAttempt(
                OUTBOX_ID, CLAIM_TOKEN, NOW.plusSeconds(1)
        )).thenReturn(java.util.OptionalInt.of(1));

        when(deliveryAttemptService.beginDeliveryAttempt(
                secondOutboxId, secondClaimToken, NOW.plusSeconds(4)
        )).thenReturn(java.util.OptionalInt.of(1));

        when(transitionService.markSent(
                OUTBOX_ID, CLAIM_TOKEN, NOW.plusSeconds(2)
        )).thenReturn(true);

        when(transitionService.markSent(
                secondOutboxId, secondClaimToken, NOW.plusSeconds(5)
        )).thenReturn(true);

        emailProvider.enqueue(EmailDeliveryResult.success());
        emailProvider.enqueue(EmailDeliveryResult.success());

        EmailOutboxDispatcher.DispatchSummary summary =
                advancingDispatcher.dispatchOnce();

        assertEquals(2, summary.claimed());
        assertEquals(2, summary.sent());
        assertEquals(0, summary.retryScheduled());
        assertEquals(0, summary.failed());
        assertEquals(0, summary.skipped());

        assertEquals(6, clockReads.get());
        assertEquals(2, emailProvider.sentMessages().size());

        verify(claimService).claimAvailable(
                1, NOW, NOW.plus(Duration.ofMinutes(2))
        );

        verify(claimService).claimAvailable(
                1,
                NOW.plusSeconds(3),
                NOW.plusSeconds(3).plus(Duration.ofMinutes(2))
        );

        verifyNoMoreInteractions(claimService);
    }

    @Test
    void shouldRejectLeaseOverflowBeforeClaimingMessages() {
        Clock nearMaximumClock = Clock.fixed(
                Instant.MAX.minusSeconds(1),
                ZoneOffset.UTC
        );

        EmailOutboxDispatcher overflowDispatcher =
                createDispatcher(nearMaximumClock);

        assertThrows(
                IllegalStateException.class,
                overflowDispatcher::dispatchOnce
        );

        verifyNoInteractions(claimService);
    }

    private EmailOutboxDispatcher createDispatcher(Clock clock) {
        return new EmailOutboxDispatcher(
                claimService,
                deliveryAttemptService,
                transitionService,
                payloadEncryptor,
                payloadDecoder,
                emailComposer,
                emailProvider,
                retryPolicy,
                dispatcherProperties,
                clock
        );
    }

    private void stubClaimedMessages(
            ClaimedEmailOutboxMessage message
    ) {
        when(claimService.claimAvailable(
                1,
                NOW,
                NOW.plus(Duration.ofMinutes(2))
        )).thenReturn(
                List.of(message),
                List.of()
        );
    }

    private ClaimedEmailOutboxMessage createMessage(
            String eventType,
            String plaintext
    ) {
        return createMessage(
                OUTBOX_ID,
                CLAIM_TOKEN,
                eventType,
                plaintext
        );
    }

    private ClaimedEmailOutboxMessage createMessage(
            UUID outboxId,
            UUID claimToken,
            String eventType,
            String plaintext
    ) {
        EmailOutboxPayloadEncryptor.EncryptedPayload encrypted =
                payloadEncryptor.encrypt(
                        outboxId,
                        USER_ID,
                        plaintext.getBytes(StandardCharsets.UTF_8)
                );

        return new ClaimedEmailOutboxMessage(
                outboxId,
                USER_ID,
                eventType,
                "user@example.com",
                encrypted.ciphertext(),
                encrypted.nonce(),
                encrypted.keyVersion(),
                claimToken,
                NOW.plus(Duration.ofMinutes(2))
        );
    }

    private static String validPayload() {
        return """
                {
                  "schemaVersion": 1,
                  "userId": "%s",
                  "verificationToken": "%s"
                }
                """.formatted(USER_ID, RAW_TOKEN);
    }

    private static final class FakeEmailProvider
            implements EmailProvider {

        private final Queue<EmailDeliveryResult> results =
                new ArrayDeque<>();

        private final List<EmailMessage> sentMessages =
                new java.util.ArrayList<>();

        private RuntimeException exception;

        void enqueue(EmailDeliveryResult result) {
            results.add(result);
        }

        void setException(RuntimeException exception) {
            this.exception = exception;
        }

        List<EmailMessage> sentMessages() {
            return List.copyOf(sentMessages);
        }

        @Override
        public EmailDeliveryResult send(EmailMessage message) {
            if (exception != null) {
                RuntimeException configuredException = exception;
                exception = null;
                throw configuredException;
            }

            sentMessages.add(message);

            EmailDeliveryResult result = results.poll();

            if (result == null) {
                throw new IllegalStateException(
                        "No fake provider result configured"
                );
            }

            return result;
        }
    }
}
