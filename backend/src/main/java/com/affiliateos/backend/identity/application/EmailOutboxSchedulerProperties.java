package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

@ConfigurationProperties(
        prefix = "affiliateos.identity.email-outbox.scheduler"
)
public class EmailOutboxSchedulerProperties {

    private Duration fixedDelay = Duration.ofSeconds(5);

    public Duration getFixedDelay() {
        return fixedDelay;
    }

    public void setFixedDelay(Duration fixedDelay) {
        Objects.requireNonNull(
                fixedDelay,
                "Email outbox scheduler fixed delay cannot be null"
        );

        if (fixedDelay.isZero() || fixedDelay.isNegative()) {
            throw new IllegalArgumentException(
                    "Email outbox scheduler fixed delay must be positive"
            );
        }

        this.fixedDelay = fixedDelay;
    }
}
