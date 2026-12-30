package com.affiliateos.backend.analytics.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Refresh run state machine (4.10 §2.4): QUEUED -> RUNNING -> SUCCEEDED |
 * PARTIAL | FAILED; QUEUED -> FAILED (queue failure). Terminal states never
 * change; retrying creates a new run.
 */
public enum RefreshRunStatus {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    PARTIAL,
    FAILED;

    public boolean isActive() {
        return this == QUEUED || this == RUNNING;
    }

    public boolean isTerminal() {
        return this == SUCCEEDED || this == PARTIAL || this == FAILED;
    }

    public Set<RefreshRunStatus> allowedNext() {
        return switch (this) {
            case QUEUED -> EnumSet.of(RUNNING, FAILED);
            case RUNNING -> EnumSet.of(SUCCEEDED, PARTIAL, FAILED);
            case SUCCEEDED, PARTIAL, FAILED -> EnumSet.noneOf(RefreshRunStatus.class);
        };
    }
}
