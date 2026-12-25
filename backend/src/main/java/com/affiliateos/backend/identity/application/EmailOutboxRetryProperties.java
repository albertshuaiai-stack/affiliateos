package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

@ConfigurationProperties(prefix = "affiliateos.identity.email-outbox.retry")
public class EmailOutboxRetryProperties {

    private int maxAttempts = 5;

    private Duration initialDelay = Duration.ofSeconds(30);

    private Duration maxDelay = Duration.ofHours(1);

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        if (maxAttempts <= 0) {
            throw new IllegalArgumentException(
                    "Maximum delivery attempts must be positive"
            );
        }

        this.maxAttempts = maxAttempts;
    }

    public Duration getInitialDelay() {
        return initialDelay;
    }

    public void setInitialDelay(Duration initialDelay) {
        requirePositiveDuration(initialDelay, "Initial retry delay");

        this.initialDelay = initialDelay;
    }

    public Duration getMaxDelay() {
        return maxDelay;
    }

    public void setMaxDelay(Duration maxDelay) {
        requirePositiveDuration(maxDelay, "Maximum retry delay");

        this.maxDelay = maxDelay;
    }

    private static void requirePositiveDuration(
            Duration duration,
            String description
    ) {
        Objects.requireNonNull(
                duration,
                description + " cannot be null"
        );

        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(
                    description + " must be positive"
            );
        }
    }
}
