package com.affiliateos.backend.analytics.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Anomaly state machine (4.10 §2.4 / §3.3.5): OPEN -> ACKNOWLEDGED ->
 * RESOLVED; OPEN | ACKNOWLEDGED -> RESOLVED (direct resolve allowed, design
 * error table only rejects terminal rows); OPEN | ACKNOWLEDGED -> DISMISSED.
 * RESOLVED and DISMISSED are final.
 */
public enum AnomalyStatus {
    OPEN,
    ACKNOWLEDGED,
    RESOLVED,
    DISMISSED;

    public boolean isTerminal() {
        return this == RESOLVED || this == DISMISSED;
    }

    public Set<AnomalyStatus> allowedNext() {
        return switch (this) {
            case OPEN -> EnumSet.of(ACKNOWLEDGED, RESOLVED, DISMISSED);
            case ACKNOWLEDGED -> EnumSet.of(RESOLVED, DISMISSED);
            case RESOLVED, DISMISSED -> EnumSet.noneOf(AnomalyStatus.class);
        };
    }
}
