package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

@ConfigurationProperties(prefix = "affiliateos.identity.email-outbox.dispatcher")
public class EmailOutboxDispatcherProperties {

    private int batchSize = 10;

    private Duration leaseDuration = Duration.ofMinutes(2);

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException(
                    "Email outbox dispatcher batch size must be positive"
            );
        }

        this.batchSize = batchSize;
    }

    public Duration getLeaseDuration() {
        return leaseDuration;
    }

    public void setLeaseDuration(Duration leaseDuration) {
        Objects.requireNonNull(
                leaseDuration,
                "Email outbox dispatcher lease duration cannot be null"
        );

        if (leaseDuration.isZero() || leaseDuration.isNegative()) {
            throw new IllegalArgumentException(
                    "Email outbox dispatcher lease duration must be positive"
            );
        }

        this.leaseDuration = leaseDuration;
    }
}
