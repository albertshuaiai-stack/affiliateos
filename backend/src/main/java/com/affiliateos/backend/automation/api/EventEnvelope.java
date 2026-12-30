package com.affiliateos.backend.automation.api;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record EventEnvelope(
        UUID eventId,
        String eventType,
        UUID workspaceId,
        JsonNode payload,
        Instant occurredAt
) {
}
