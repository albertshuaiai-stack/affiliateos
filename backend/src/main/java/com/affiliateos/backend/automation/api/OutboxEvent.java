package com.affiliateos.backend.automation.api;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

public record OutboxEvent(
        String eventType,
        UUID workspaceId,
        String aggregateType,
        String aggregateId,
        JsonNode payload,
        String dedupeKey
) {
}
