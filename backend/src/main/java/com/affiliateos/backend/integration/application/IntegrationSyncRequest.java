package com.affiliateos.backend.integration.application;

import java.time.Instant;
import java.util.UUID;

public record IntegrationSyncRequest(
        UUID syncRunId,
        Instant windowStart,
        Instant windowEnd,
        String cursor
) {
}
