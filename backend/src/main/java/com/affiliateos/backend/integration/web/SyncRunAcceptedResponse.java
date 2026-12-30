package com.affiliateos.backend.integration.web;

import com.affiliateos.backend.integration.domain.IntegrationSyncRun;

import java.util.UUID;

public record SyncRunAcceptedResponse(
        UUID syncRunId,
        String status
) {

    public static SyncRunAcceptedResponse from(IntegrationSyncRun run) {
        return new SyncRunAcceptedResponse(run.getId(), run.getStatus().name());
    }
}
