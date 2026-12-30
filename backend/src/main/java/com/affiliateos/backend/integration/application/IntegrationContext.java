package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.integration.support.IntegrationHttpPolicy;

import java.util.Map;
import java.util.UUID;

/**
 * In-memory execution context handed to an adapter for test/sync. Decrypted
 * credential payloads exist only inside this context during the call; they
 * must never be persisted, logged or returned to API clients.
 */
public record IntegrationContext(
        UUID workspaceId,
        UUID connectionId,
        String providerCode,
        String externalAccountId,
        Map<String, Object> config,
        Map<String, Map<String, Object>> credentials,
        IntegrationHttpPolicy httpPolicy
) {

    public IntegrationContext {
        config = config == null ? Map.of() : Map.copyOf(config);
        credentials = credentials == null ? Map.of() : Map.copyOf(credentials);
    }
}
