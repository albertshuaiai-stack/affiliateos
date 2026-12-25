package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.infrastructure.EmailOutboxDeliveryStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Transaction boundaries for conditional email outbox state transitions.
 *
 * Provider network operations must not run inside these transactions.
 * A false result means that the claim is no longer owned or its lease expired.
 */
@Service
public class EmailOutboxDeliveryTransitionService {

    private static final Pattern FAILURE_CODE_PATTERN =
            Pattern.compile("[A-Z][A-Z0-9_]{0,99}");

    private final EmailOutboxDeliveryStore deliveryStore;

    public EmailOutboxDeliveryTransitionService(
            EmailOutboxDeliveryStore deliveryStore
    ) {
        this.deliveryStore = Objects.requireNonNull(
                deliveryStore,
                "Delivery store cannot be null"
        );
    }

    @Transactional
    public boolean markSent(
            UUID id,
            UUID claimToken,
            Instant now
    ) {
        validateOwnershipArguments(id, claimToken, now);

        return deliveryStore.markSent(id, claimToken, now);
    }

    @Transactional
    public boolean scheduleRetry(
            UUID id,
            UUID claimToken,
            Instant now,
            Instant nextAvailableAt,
            String failureCode
    ) {
        validateOwnershipArguments(id, claimToken, now);
        Objects.requireNonNull(
                nextAvailableAt,
                "Next available time cannot be null"
        );

        if (nextAvailableAt.isBefore(now)) {
            throw new IllegalArgumentException(
                    "Next available time cannot be before retry time"
            );
        }

        String validatedFailureCode = validateFailureCode(failureCode);

        return deliveryStore.scheduleRetry(
                id,
                claimToken,
                now,
                nextAvailableAt,
                validatedFailureCode
        );
    }

    @Transactional
    public boolean markFailed(
            UUID id,
            UUID claimToken,
            Instant now,
            String failureCode
    ) {
        validateOwnershipArguments(id, claimToken, now);

        String validatedFailureCode = validateFailureCode(failureCode);

        return deliveryStore.markFailed(
                id,
                claimToken,
                now,
                validatedFailureCode
        );
    }

    private static void validateOwnershipArguments(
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
    }

    private static String validateFailureCode(String failureCode) {
        Objects.requireNonNull(
                failureCode,
                "Failure code cannot be null"
        );

        if (!FAILURE_CODE_PATTERN.matcher(failureCode).matches()) {
            throw new IllegalArgumentException(
                    "Failure code must be a controlled uppercase identifier"
            );
        }

        return failureCode;
    }
}
