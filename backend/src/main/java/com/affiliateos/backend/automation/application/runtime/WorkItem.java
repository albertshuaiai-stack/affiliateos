package com.affiliateos.backend.automation.application.runtime;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record WorkItem(
        UUID id,
        UUID workspaceId,
        String type,
        int attempt,
        int maxAttempts,
        String idempotencyKey,
        Instant deadlineAt,
        JsonNode input,
        Instant occurredAt
) {
}
