package com.affiliateos.backend.identity.application;

import org.springframework.scheduling.annotation.Scheduled;

import java.util.Objects;

/**
 * Periodically triggers the email outbox dispatcher.
 *
 * Scheduling is activated only by the conditional scheduler configuration.
 */
public class EmailOutboxScheduler {

    private final EmailOutboxDispatcher dispatcher;

    public EmailOutboxScheduler(EmailOutboxDispatcher dispatcher) {
        this.dispatcher = Objects.requireNonNull(
                dispatcher,
                "Email outbox dispatcher cannot be null"
        );
    }

    @Scheduled(
            fixedDelayString =
                    "${affiliateos.identity.email-outbox.scheduler.fixed-delay:5s}"
    )
    public void dispatch() {
        dispatcher.dispatchOnce();
    }
}
