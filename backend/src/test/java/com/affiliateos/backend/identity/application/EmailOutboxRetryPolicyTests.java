package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class EmailOutboxRetryPolicyTests {

    private static final Instant FAILURE_TIME =
            Instant.parse("2026-01-01T00:00:00Z");

    private EmailOutboxRetryPolicy defaultPolicy() {
        return new EmailOutboxRetryPolicy(
                new EmailOutboxRetryProperties()
        );
    }

    @Test
    void firstFailedAttemptShouldUseInitialDelay() {
        Optional<Instant> result =
                defaultPolicy().calculateNextRetryAt(
                        1,
                        FAILURE_TIME
                );

        assertEquals(
                Optional.of(FAILURE_TIME.plusSeconds(30)),
                result
        );
    }

    @Test
    void retryDelayShouldGrowExponentially() {
        EmailOutboxRetryPolicy policy = defaultPolicy();

        assertEquals(
                Optional.of(FAILURE_TIME.plusSeconds(30)),
                policy.calculateNextRetryAt(1, FAILURE_TIME)
        );

        assertEquals(
                Optional.of(FAILURE_TIME.plusSeconds(60)),
                policy.calculateNextRetryAt(2, FAILURE_TIME)
        );

        assertEquals(
                Optional.of(FAILURE_TIME.plusSeconds(120)),
                policy.calculateNextRetryAt(3, FAILURE_TIME)
        );

        assertEquals(
                Optional.of(FAILURE_TIME.plusSeconds(240)),
                policy.calculateNextRetryAt(4, FAILURE_TIME)
        );
    }

    @Test
    void retryDelayMustNotExceedMaximumDelay() {
        EmailOutboxRetryProperties properties =
                new EmailOutboxRetryProperties();

        properties.setMaxAttempts(20);

        EmailOutboxRetryPolicy policy =
                new EmailOutboxRetryPolicy(properties);

        assertEquals(
                Optional.of(FAILURE_TIME.plus(Duration.ofMinutes(32))),
                policy.calculateNextRetryAt(7, FAILURE_TIME)
        );

        assertEquals(
                Optional.of(FAILURE_TIME.plus(Duration.ofHours(1))),
                policy.calculateNextRetryAt(8, FAILURE_TIME)
        );
    }

    @Test
    void maximumAttemptCountMustIncludeInitialAttempt() {
        EmailOutboxRetryPolicy policy = defaultPolicy();

        assertTrue(
                policy.calculateNextRetryAt(4, FAILURE_TIME).isPresent()
        );

        assertTrue(
                policy.calculateNextRetryAt(5, FAILURE_TIME).isEmpty()
        );

        assertTrue(
                policy.calculateNextRetryAt(6, FAILURE_TIME).isEmpty()
        );
    }

    @Test
    void shouldSupportCustomRetryConfiguration() {
        EmailOutboxRetryProperties properties =
                new EmailOutboxRetryProperties();

        properties.setMaxAttempts(4);
        properties.setInitialDelay(Duration.ofSeconds(10));
        properties.setMaxDelay(Duration.ofSeconds(25));

        EmailOutboxRetryPolicy policy =
                new EmailOutboxRetryPolicy(properties);

        assertEquals(
                Optional.of(FAILURE_TIME.plusSeconds(10)),
                policy.calculateNextRetryAt(1, FAILURE_TIME)
        );

        assertEquals(
                Optional.of(FAILURE_TIME.plusSeconds(20)),
                policy.calculateNextRetryAt(2, FAILURE_TIME)
        );

        assertEquals(
                Optional.of(FAILURE_TIME.plusSeconds(25)),
                policy.calculateNextRetryAt(3, FAILURE_TIME)
        );

        assertTrue(
                policy.calculateNextRetryAt(4, FAILURE_TIME).isEmpty()
        );
    }

    @Test
    void shouldRejectZeroOrNegativeDeliveryAttemptCount() {
        EmailOutboxRetryPolicy policy = defaultPolicy();

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateNextRetryAt(0, FAILURE_TIME)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateNextRetryAt(-1, FAILURE_TIME)
        );
    }

    @Test
    void shouldRejectNullFailureTime() {
        assertThrows(
                NullPointerException.class,
                () -> defaultPolicy().calculateNextRetryAt(1, null)
        );
    }

    @Test
    void shouldRejectRetryTimeOverflow() {
        EmailOutboxRetryPolicy policy = defaultPolicy();

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateNextRetryAt(
                        1,
                        Instant.MAX
                )
        );
    }
}
