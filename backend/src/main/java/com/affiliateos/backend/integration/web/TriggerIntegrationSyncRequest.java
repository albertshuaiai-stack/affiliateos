package com.affiliateos.backend.integration.web;

import java.time.Instant;

public record TriggerIntegrationSyncRequest(
        Instant windowStart,
        Instant windowEnd
) {
}
