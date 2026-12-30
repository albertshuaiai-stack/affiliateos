package com.affiliateos.backend.analytics.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Export job state machine (4.10 §2.4): QUEUED -> RUNNING -> SUCCEEDED |
 * FAILED; SUCCEEDED -> EXPIRED (worker cleanup once expires_at passed).
 * FAILED and EXPIRED are terminal; a new export is a new job.
 */
public enum ExportJobStatus {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    EXPIRED;

    public boolean isTerminal() {
        return this == FAILED || this == EXPIRED;
    }

    public Set<ExportJobStatus> allowedNext() {
        return switch (this) {
            case QUEUED -> EnumSet.of(RUNNING, FAILED);
            case RUNNING -> EnumSet.of(SUCCEEDED, FAILED);
            case SUCCEEDED -> EnumSet.of(EXPIRED);
            case FAILED, EXPIRED -> EnumSet.noneOf(ExportJobStatus.class);
        };
    }
}
