package com.affiliateos.backend.tracking.domain;

import java.util.Map;
import java.util.Set;

/**
 * Conversion lifecycle (4.6 §2.5). Illegal transitions never change the state.
 */
public enum ConversionStatus {
    PENDING,
    APPROVED,
    REJECTED,
    REVERSED;

    private static final Map<ConversionStatus, Set<ConversionStatus>> ALLOWED = Map.of(
            PENDING, Set.of(APPROVED, REJECTED, REVERSED),
            APPROVED, Set.of(REVERSED),
            REJECTED, Set.of(),
            REVERSED, Set.of()
    );

    public boolean canTransitionTo(ConversionStatus next) {
        return next != null && ALLOWED.get(this).contains(next);
    }

    public boolean isTerminal() {
        return this == REJECTED || this == REVERSED;
    }
}
