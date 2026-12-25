package com.affiliateos.backend.identity.application;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Manually triggered email outbox dispatcher.
 *
 * Claiming, delivery-attempt registration and state transitions are delegated
 * to separate transactional services. Payload processing and Provider calls
 * therefore happen outside database transactions.
 *
 * Delivery is at-least-once: a Provider may accept a message immediately
 * before the worker crashes or loses its lease, allowing a later retry to
 * deliver the same message again.
 */
@Service
public class EmailOutboxDispatcher {

    private static final String EMAIL_VERIFICATION_EVENT_TYPE =
            "EMAIL_VERIFICATION_REQUESTED";

    private static final String UNSUPPORTED_EVENT_TYPE =
            "UNSUPPORTED_EVENT_TYPE";

    private static final String PAYLOAD_PROCESSING_FAILED =
            "PAYLOAD_PROCESSING_FAILED";

    private static final String EMAIL_PROVIDER_ERROR =
            "EMAIL_PROVIDER_ERROR";

    private static final String RETRY_TIME_OVERFLOW =
            "RETRY_TIME_OVERFLOW";

    private final EmailOutboxClaimService claimService;
    private final EmailOutboxDeliveryAttemptService deliveryAttemptService;
    private final EmailOutboxDeliveryTransitionService transitionService;
    private final EmailOutboxPayloadEncryptor payloadEncryptor;
    private final EmailVerificationPayloadDecoder payloadDecoder;
    private final EmailVerificationEmailComposer emailComposer;
    private final EmailProvider emailProvider;
    private final EmailOutboxRetryPolicy retryPolicy;
    private final EmailOutboxDispatcherProperties properties;
    private final Clock clock;

    public EmailOutboxDispatcher(
            EmailOutboxClaimService claimService,
            EmailOutboxDeliveryAttemptService deliveryAttemptService,
            EmailOutboxDeliveryTransitionService transitionService,
            EmailOutboxPayloadEncryptor payloadEncryptor,
            EmailVerificationPayloadDecoder payloadDecoder,
            EmailVerificationEmailComposer emailComposer,
            EmailProvider emailProvider,
            EmailOutboxRetryPolicy retryPolicy,
            EmailOutboxDispatcherProperties properties,
            Clock clock
    ) {
        this.claimService = Objects.requireNonNull(
                claimService,
                "Claim service cannot be null"
        );
        this.deliveryAttemptService = Objects.requireNonNull(
                deliveryAttemptService,
                "Delivery attempt service cannot be null"
        );
        this.transitionService = Objects.requireNonNull(
                transitionService,
                "Transition service cannot be null"
        );
        this.payloadEncryptor = Objects.requireNonNull(
                payloadEncryptor,
                "Payload encryptor cannot be null"
        );
        this.payloadDecoder = Objects.requireNonNull(
                payloadDecoder,
                "Payload decoder cannot be null"
        );
        this.emailComposer = Objects.requireNonNull(
                emailComposer,
                "Email composer cannot be null"
        );
        this.emailProvider = Objects.requireNonNull(
                emailProvider,
                "Email provider cannot be null"
        );
        this.retryPolicy = Objects.requireNonNull(
                retryPolicy,
                "Retry policy cannot be null"
        );
        this.properties = Objects.requireNonNull(
                properties,
                "Dispatcher properties cannot be null"
        );
        this.clock = Objects.requireNonNull(
                clock,
                "Clock cannot be null"
        );
    }

    public DispatchSummary dispatchOnce() {
        int claimed = 0;
        int sent = 0;
        int retryScheduled = 0;
        int failed = 0;
        int skipped = 0;

        while (claimed < properties.getBatchSize()) {
            Instant claimTime = clock.instant();

            Instant leaseUntil;

            try {
                leaseUntil = claimTime.plus(properties.getLeaseDuration());
            } catch (DateTimeException | ArithmeticException exception) {
                throw new IllegalStateException(
                        "Unable to calculate email outbox claim lease",
                        exception
                );
            }

            List<ClaimedEmailOutboxMessage> messages =
                    claimService.claimAvailable(
                            1,
                            claimTime,
                            leaseUntil
                    );

            if (messages.isEmpty()) {
                break;
            }

            if (messages.size() != 1) {
                throw new IllegalStateException(
                        "Email outbox claim must return at most one message"
                );
            }

            claimed++;

            Outcome outcome = processMessage(messages.getFirst());

            switch (outcome) {
                case SENT -> sent++;
                case RETRY_SCHEDULED -> retryScheduled++;
                case FAILED -> failed++;
                case SKIPPED -> skipped++;
            }
        }

        return new DispatchSummary(
                claimed,
                sent,
                retryScheduled,
                failed,
                skipped
        );
    }

    private Outcome processMessage(ClaimedEmailOutboxMessage message) {

        if (!EMAIL_VERIFICATION_EVENT_TYPE.equals(message.eventType())) {
            return markFailed(message, UNSUPPORTED_EVENT_TYPE);
        }

        EmailMessage emailMessage;

        try {
            emailMessage = prepareEmailMessage(message);
        } catch (RuntimeException exception) {
            return markFailed(message, PAYLOAD_PROCESSING_FAILED);
        }

        OptionalInt attemptCount =
                deliveryAttemptService.beginDeliveryAttempt(
                        message.id(),
                        message.claimToken(),
                        clock.instant()
                );

        if (attemptCount.isEmpty()) {
            return Outcome.SKIPPED;
        }

        EmailDeliveryResult result;

        try {
            result = Objects.requireNonNull(
                    emailProvider.send(emailMessage),
                    "Email provider returned a null result"
            );
        } catch (RuntimeException exception) {
            result = EmailDeliveryResult.transientFailure(
                    EMAIL_PROVIDER_ERROR
            );
        }

        return processDeliveryResult(
                message,
                attemptCount.getAsInt(),
                result
        );
    }

    private EmailMessage prepareEmailMessage(
            ClaimedEmailOutboxMessage message
    ) {
        byte[] plaintext = null;

        try {
            plaintext = payloadEncryptor.decrypt(
                    message.id(),
                    message.aggregateId(),
                    message.payloadCiphertext(),
                    message.payloadNonce(),
                    message.encryptionKeyVersion()
            );

            EmailVerificationPayloadDecoder.DecodedPayload decoded =
                    payloadDecoder.decode(
                            plaintext,
                            message.aggregateId()
                    );

            return emailComposer.compose(
                    message.recipientEmail(),
                    decoded.verificationToken()
            );

        } finally {
            if (plaintext != null) {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    private Outcome processDeliveryResult(
            ClaimedEmailOutboxMessage message,
            int attemptCount,
            EmailDeliveryResult result
    ) {
        Instant transitionTime = clock.instant();

        return switch (result.status()) {
            case SUCCESS -> transitionService.markSent(
                    message.id(),
                    message.claimToken(),
                    transitionTime
            ) ? Outcome.SENT : Outcome.SKIPPED;

            case PERMANENT_FAILURE -> markFailed(
                    message,
                    result.failureCode()
            );

            case TRANSIENT_FAILURE -> scheduleRetryOrFail(
                    message,
                    attemptCount,
                    transitionTime,
                    result.failureCode()
            );
        };
    }

    private Outcome scheduleRetryOrFail(
            ClaimedEmailOutboxMessage message,
            int attemptCount,
            Instant failureTime,
            String failureCode
    ) {
        Optional<Instant> nextRetryAt;

        try {
            nextRetryAt = retryPolicy.calculateNextRetryAt(
                    attemptCount,
                    failureTime
            );
        } catch (IllegalArgumentException exception) {
            return markFailed(message, RETRY_TIME_OVERFLOW);
        }

        if (nextRetryAt.isEmpty()) {
            return markFailed(message, failureCode);
        }

        return transitionService.scheduleRetry(
                message.id(),
                message.claimToken(),
                failureTime,
                nextRetryAt.get(),
                failureCode
        ) ? Outcome.RETRY_SCHEDULED : Outcome.SKIPPED;
    }

    private Outcome markFailed(
            ClaimedEmailOutboxMessage message,
            String failureCode
    ) {
        return transitionService.markFailed(
                message.id(),
                message.claimToken(),
                clock.instant(),
                failureCode
        ) ? Outcome.FAILED : Outcome.SKIPPED;
    }

    private enum Outcome {
        SENT,
        RETRY_SCHEDULED,
        FAILED,
        SKIPPED
    }

    public record DispatchSummary(
            int claimed,
            int sent,
            int retryScheduled,
            int failed,
            int skipped
    ) {
        public DispatchSummary {
            if (claimed < 0
                    || sent < 0
                    || retryScheduled < 0
                    || failed < 0
                    || skipped < 0) {
                throw new IllegalArgumentException(
                        "Dispatch statistics cannot be negative"
                );
            }

            if (sent + retryScheduled + failed + skipped != claimed) {
                throw new IllegalArgumentException(
                        "Dispatch statistics must account for every claimed message"
                );
            }
        }
    }
}
