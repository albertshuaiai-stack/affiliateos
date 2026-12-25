package com.affiliateos.backend.identity.application;

import com.affiliateos.backend.identity.infrastructure.EmailOutboxClaimStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Application service defining the transaction boundary for atomic
 * email outbox claiming.
 *
 * The transaction commits before this method returns to its caller.
 * Email delivery must happen outside this transaction.
 */
@Service
public class EmailOutboxClaimService {

    private final EmailOutboxClaimStore claimStore;

    public EmailOutboxClaimService(
            EmailOutboxClaimStore claimStore
    ) {
        this.claimStore = Objects.requireNonNull(
                claimStore,
                "Claim store cannot be null"
        );
    }

    @Transactional
    public List<ClaimedEmailOutboxMessage> claimAvailable(
            int batchSize,
            Instant now,
            Instant leaseUntil
    ) {

        if (batchSize <= 0) {
            throw new IllegalArgumentException(
                    "Batch size must be greater than zero"
            );
        }

        Objects.requireNonNull(now, "Current time cannot be null");
        Objects.requireNonNull(leaseUntil, "Lease until cannot be null");

        if (!leaseUntil.isAfter(now)) {
            throw new IllegalArgumentException(
                    "Lease until must be after current time"
            );
        }

        return List.copyOf(
                claimStore.claimAvailable(batchSize, now, leaseUntil)
        );
    }
}
