package com.affiliateos.backend.integration.web;

import com.affiliateos.backend.integration.domain.IntegrationSyncRun;

import java.time.Instant;
import java.util.UUID;

/**
 * Sync run projection: IDs, status, window, counts, error summary and times.
 * Cursors are opaque and not returned; credentials/raw responses never appear.
 */
public record SyncRunResponse(
        UUID id,
        UUID providerId,
        UUID connectionId,
        UUID networkAccountId,
        String sourceModule,
        String trigger,
        String status,
        Instant windowStart,
        Instant windowEnd,
        int itemsFetched,
        int itemsCreated,
        int itemsUpdated,
        int itemsSkipped,
        int itemsFailed,
        int attempt,
        String errorCode,
        String errorSummary,
        Instant startedAt,
        Instant finishedAt,
        Instant createdAt
) {

    public static SyncRunResponse from(IntegrationSyncRun run) {
        return new SyncRunResponse(
                run.getId(),
                run.getProviderId(),
                run.getConnectionId(),
                run.getNetworkAccountId(),
                run.getSourceModule().name(),
                run.getTrigger().name(),
                run.getStatus().name(),
                run.getWindowStart(),
                run.getWindowEnd(),
                run.getItemsFetched(),
                run.getItemsCreated(),
                run.getItemsUpdated(),
                run.getItemsSkipped(),
                run.getItemsFailed(),
                run.getAttempt(),
                run.getErrorCode(),
                run.getErrorSummary(),
                run.getStartedAt(),
                run.getFinishedAt(),
                run.getCreatedAt()
        );
    }
}
