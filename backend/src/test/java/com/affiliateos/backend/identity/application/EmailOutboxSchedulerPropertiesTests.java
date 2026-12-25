package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class EmailOutboxSchedulerPropertiesTests {

    @Test
    void shouldUseFiveSecondsAsDefaultFixedDelay() {
        EmailOutboxSchedulerProperties properties =
                new EmailOutboxSchedulerProperties();

        assertEquals(Duration.ofSeconds(5), properties.getFixedDelay());
    }

    @Test
    void shouldAcceptValidFixedDelay() {
        EmailOutboxSchedulerProperties properties =
                new EmailOutboxSchedulerProperties();

        properties.setFixedDelay(Duration.ofSeconds(15));

        assertEquals(Duration.ofSeconds(15), properties.getFixedDelay());
    }

    @Test
    void shouldRejectNullFixedDelay() {
        EmailOutboxSchedulerProperties properties =
                new EmailOutboxSchedulerProperties();

        assertThrows(
                NullPointerException.class,
                () -> properties.setFixedDelay(null)
        );
    }

    @Test
    void shouldRejectNonPositiveFixedDelay() {
        EmailOutboxSchedulerProperties properties =
                new EmailOutboxSchedulerProperties();

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setFixedDelay(Duration.ZERO)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setFixedDelay(Duration.ofSeconds(-1))
        );
    }
}
