package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.integration.domain.SyncRunStatus;

/**
 * Outcome reported by an adapter's {@code sync}. Error codes follow the
 * unified taxonomy (4.11 design §6.7): AUTH_FAILED, FORBIDDEN, RATE_LIMITED,
 * UPSTREAM_5XX, TIMEOUT, NETWORK, INVALID_PAYLOAD, UNSUPPORTED,
 * DATA_INTEGRITY_ERROR. Summaries must not contain secrets or raw provider
 * responses.
 */
public record SyncResult(
        SyncRunStatus status,
        int fetched,
        int created,
        int updated,
        int skipped,
        int failed,
        String cursorAfter,
        String errorCode,
        String errorSummary
) {

    public static SyncResult success(
            int fetched,
            int created,
            int updated,
            int skipped,
            String cursorAfter
    ) {
        return new SyncResult(
                SyncRunStatus.SUCCEEDED,
                fetched,
                created,
                updated,
                skipped,
                0,
                cursorAfter,
                null,
                null
        );
    }

    public static SyncResult partial(
            int fetched,
            int created,
            int updated,
            int skipped,
            int failed,
            String cursorAfter,
            String errorCode,
            String errorSummary
    ) {
        return new SyncResult(
                SyncRunStatus.PARTIAL,
                fetched,
                created,
                updated,
                skipped,
                failed,
                cursorAfter,
                errorCode,
                errorSummary
        );
    }

    public static SyncResult failed(String errorCode, String errorSummary) {
        return new SyncResult(
                SyncRunStatus.FAILED,
                0,
                0,
                0,
                0,
                0,
                null,
                errorCode,
                errorSummary
        );
    }
}
