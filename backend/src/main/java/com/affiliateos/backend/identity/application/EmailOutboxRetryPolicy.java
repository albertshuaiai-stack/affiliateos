package com.affiliateos.backend.identity.application;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure retry scheduling policy.
 *
 * The delivery attempt count represents actual provider delivery attempts,
 * not outbox claims or lease recoveries.
 *
 * The maximum attempt count includes the initial delivery attempt.
 */
public final class EmailOutboxRetryPolicy {

    private final int maxAttempts;
    private final Duration initialDelay;
    private final Duration maxDelay;

    public EmailOutboxRetryPolicy(
            EmailOutboxRetryProperties properties
    ) {
        Objects.requireNonNull(properties, "Retry properties cannot be null");

        this.maxAttempts = properties.getMaxAttempts();
        this.initialDelay = properties.getInitialDelay();
        this.maxDelay = properties.getMaxDelay();

        if (initialDelay.compareTo(maxDelay) > 0) {
            throw new IllegalArgumentException(
                    "Initial retry delay cannot exceed maximum retry delay"
            );
        }
    }

    /**
     * Calculates the next retry time after a failed delivery attempt.
     *
     * @param deliveryAttemptCount number of actual attempts already started
     * @param failureTime          time at which the current attempt failed
     * @return next retry time, or empty when the maximum attempt count
     *         has been reached
     */
    public Optional<Instant> calculateNextRetryAt(
            int deliveryAttemptCount,
            Instant failureTime
    ) {
        if (deliveryAttemptCount <= 0) {
            throw new IllegalArgumentException(
                    "Delivery attempt count must be positive"
            );
        }

        Objects.requireNonNull(
                failureTime,
                "Failure time cannot be null"
        );

        if (deliveryAttemptCount >= maxAttempts) {
            return Optional.empty();
        }

        Duration delay = calculateDelay(deliveryAttemptCount);

        try {
            return Optional.of(failureTime.plus(delay));
        } catch (DateTimeException | ArithmeticException exception) {
            throw new IllegalArgumentException(
                    "Calculated retry time exceeds the supported time range",
                    exception
            );
        }
    }

    private Duration calculateDelay(int deliveryAttemptCount) {
        Duration delay = initialDelay;

        for (int attempt = 1;
             attempt < deliveryAttemptCount;
             attempt++) {

            if (delay.compareTo(maxDelay) >= 0) {
                return maxDelay;
            }

            Duration doubled;

            try {
                doubled = delay.multipliedBy(2);
            } catch (ArithmeticException exception) {
                return maxDelay;
            }

            delay = doubled.compareTo(maxDelay) > 0
                    ? maxDelay
                    : doubled;
        }

        return delay;
    }
}
