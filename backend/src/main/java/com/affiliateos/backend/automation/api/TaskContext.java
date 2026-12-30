package com.affiliateos.backend.automation.api;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record TaskContext(
        UUID taskRunId,
        UUID workspaceId,
        String taskType,
        JsonNode config,
        int attempt,
        int maxAttempts,
        Instant deadlineAt,
        String idempotencyKey
) {
}
