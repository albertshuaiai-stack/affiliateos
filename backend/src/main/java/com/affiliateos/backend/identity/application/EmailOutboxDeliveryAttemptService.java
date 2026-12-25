package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.infrastructure.EmailOutboxDeliveryStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Defines the transaction boundary for beginning an email delivery attempt.
 *
 * The transaction commits before this method returns. Provider network
 * operations must happen after this method has returned successfully.
 */
@Service
public class EmailOutboxDeliveryAttemptService {

    private final EmailOutboxDeliveryStore deliveryStore;

    public EmailOutboxDeliveryAttemptService(
            EmailOutboxDeliveryStore deliveryStore
    ) {
        this.deliveryStore = Objects.requireNonNull(
                deliveryStore,
                "Delivery store cannot be null"
        );
    }

    @Transactional
    public OptionalInt beginDeliveryAttempt(
            UUID id,
            UUID claimToken,
            Instant now
    ) {
        Objects.requireNonNull(id, "Outbox ID cannot be null");
        Objects.requireNonNull(
                claimToken,
                "Claim token cannot be null"
        );
        Objects.requireNonNull(now, "Current time cannot be null");

        return deliveryStore.beginDeliveryAttempt(
                id,
                claimToken,
                now
        );
    }
}
