package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class EmailOutboxRetryPropertiesTests {

    @Test
    void defaultsShouldProvideBoundedRetryConfiguration() {
        EmailOutboxRetryProperties properties =
                new EmailOutboxRetryProperties();

        assertEquals(5, properties.getMaxAttempts());
        assertEquals(Duration.ofSeconds(30), properties.getInitialDelay());
        assertEquals(Duration.ofHours(1), properties.getMaxDelay());
    }

    @Test
    void shouldAcceptValidConfiguration() {
        EmailOutboxRetryProperties properties =
                new EmailOutboxRetryProperties();

        properties.setMaxAttempts(8);
        properties.setInitialDelay(Duration.ofSeconds(10));
        properties.setMaxDelay(Duration.ofMinutes(30));

        assertEquals(8, properties.getMaxAttempts());
        assertEquals(Duration.ofSeconds(10), properties.getInitialDelay());
        assertEquals(Duration.ofMinutes(30), properties.getMaxDelay());
    }

    @Test
    void shouldRejectNonPositiveMaximumAttempts() {
        EmailOutboxRetryProperties properties =
                new EmailOutboxRetryProperties();

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setMaxAttempts(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setMaxAttempts(-1)
        );
    }

    @Test
    void shouldRejectNonPositiveInitialDelay() {
        EmailOutboxRetryProperties properties =
                new EmailOutboxRetryProperties();

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setInitialDelay(Duration.ZERO)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setInitialDelay(Duration.ofSeconds(-1))
        );
    }

    @Test
    void shouldRejectNonPositiveMaximumDelay() {
        EmailOutboxRetryProperties properties =
                new EmailOutboxRetryProperties();

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setMaxDelay(Duration.ZERO)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setMaxDelay(Duration.ofSeconds(-1))
        );
    }

    @Test
    void durationSettersShouldNotDependOnPropertyBindingOrder() {
        EmailOutboxRetryProperties properties =
                new EmailOutboxRetryProperties();

        properties.setInitialDelay(Duration.ofHours(2));
        properties.setMaxDelay(Duration.ofHours(3));

        assertEquals(Duration.ofHours(2), properties.getInitialDelay());
        assertEquals(Duration.ofHours(3), properties.getMaxDelay());
    }

    @Test
    void shouldRejectNullDurations() {
        EmailOutboxRetryProperties properties =
                new EmailOutboxRetryProperties();

        assertThrows(
                NullPointerException.class,
                () -> properties.setInitialDelay(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> properties.setMaxDelay(null)
        );
    }
}
