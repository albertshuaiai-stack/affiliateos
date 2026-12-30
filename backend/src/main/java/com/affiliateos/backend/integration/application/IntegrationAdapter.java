package com.affiliateos.backend.integration.application;

import java.util.Map;
import java.util.Set;

/**
 * Provider adapter SPI (4.11 design §1.1/§1.4). One Spring bean per provider
 * code; adapters are registered through {@link IntegrationAdapterRegistry}.
 *
 * <p>Adapters never touch other modules' repositories; writes to target
 * modules (when a real sync is implemented in a later phase) go through the
 * target module's application services. Adapters never persist credentials
 * and never log secret payloads.</p>
 */
public interface IntegrationAdapter {

    String providerCode();

    /**
     * Outbound hosts this adapter may call (exact host or {@code *.suffix}).
     * Used to build the SSRF allowlist of the shared HTTP client.
     */
    Set<String> allowedHosts();

    /**
     * Credential kinds this provider accepts in {@code PUT .../credentials/{kind}}.
     */
    Set<String> credentialKinds();

    /**
     * Credential kinds that must be ACTIVE before test/sync is allowed.
     */
    default Set<String> requiredCredentialKinds() {
        return credentialKinds();
    }

    /**
     * Validates non-secret connection config. Throws
     * {@link InvalidIntegrationRequestException} (400 VALIDATION_FAILED) on
     * schema violations.
     */
    void validateConfig(Map<String, Object> config);

    /**
     * Validates the plaintext credential payload against the provider schema.
     * Throws {@link InvalidCredentialPayloadException} (400
     * INVALID_CREDENTIAL_PAYLOAD) on schema violations. Error messages must
     * never repeat secret values.
     */
    void validateCredentialPayload(String credentialKind, Map<String, Object> payload);

    ConnectionTestResult testConnection(IntegrationContext context);

    SyncResult sync(IntegrationContext context, IntegrationSyncRequest request);
}
