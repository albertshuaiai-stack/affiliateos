package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.integration.domain.CredentialStatus;
import com.affiliateos.backend.integration.domain.IntegrationConnection;
import com.affiliateos.backend.integration.domain.IntegrationCredential;
import com.affiliateos.backend.integration.domain.IntegrationProvider;
import com.affiliateos.backend.integration.infrastructure.IntegrationCredentialRepository;
import com.affiliateos.backend.integration.support.IntegrationCredentialEncryptor;
import com.affiliateos.backend.integration.support.IntegrationHttpPolicy;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Builds the in-memory {@link IntegrationContext} for an adapter call:
 * decrypts ACTIVE credentials for the adapter's declared kinds and derives
 * the outbound HTTP policy from the provider catalog row. Decrypted payloads
 * are only held in memory for the duration of the call.
 */
@Component
public class IntegrationContextFactory {

    private final IntegrationCredentialRepository credentialRepository;
    private final IntegrationCredentialEncryptor encryptor;
    private final JsonMapper jsonMapper;

    public IntegrationContextFactory(
            IntegrationCredentialRepository credentialRepository,
            IntegrationCredentialEncryptor encryptor,
            JsonMapper jsonMapper
    ) {
        this.credentialRepository = credentialRepository;
        this.encryptor = encryptor;
        this.jsonMapper = jsonMapper;
    }

    public void requireRequiredCredentials(
            UUID workspaceId,
            IntegrationConnection connection,
            IntegrationAdapter adapter
    ) {
        for (String kind : adapter.requiredCredentialKinds()) {
            if (!credentialRepository.existsByWorkspaceIdAndConnectionIdAndCredentialKindAndStatus(
                    workspaceId,
                    connection.getId(),
                    kind,
                    CredentialStatus.ACTIVE
            )) {
                throw new CredentialNotConfiguredException();
            }
        }
    }

    public IntegrationContext buildContext(
            UUID workspaceId,
            IntegrationConnection connection,
            IntegrationProvider provider,
            IntegrationAdapter adapter
    ) {
        Map<String, Map<String, Object>> credentials = new LinkedHashMap<>();
        for (String kind : adapter.credentialKinds()) {
            Optional<IntegrationCredential> active = credentialRepository
                    .findFirstByWorkspaceIdAndConnectionIdAndCredentialKindAndStatusOrderByVersionDesc(
                            workspaceId,
                            connection.getId(),
                            kind,
                            CredentialStatus.ACTIVE
                    );
            if (active.isEmpty()) {
                continue;
            }
            IntegrationCredential credential = active.get();
            byte[] plaintext = encryptor.decrypt(
                    workspaceId,
                    connection.getId(),
                    credential.getCredentialKind(),
                    credential.getCredentialSchemaVersion(),
                    credential.getPayloadCiphertext(),
                    credential.getPayloadNonce(),
                    credential.getKeyVersion()
            );
            credentials.put(kind, parsePayload(plaintext));
        }
        return new IntegrationContext(
                workspaceId,
                connection.getId(),
                provider.getCode(),
                connection.getExternalAccountId(),
                connection.getConfig(),
                credentials,
                policyFor(provider, adapter)
        );
    }

    public IntegrationHttpPolicy policyFor(
            IntegrationProvider provider,
            IntegrationAdapter adapter
    ) {
        return new IntegrationHttpPolicy(
                provider.getCode(),
                adapter.allowedHosts(),
                provider.getMaxRetryAttempts(),
                provider.getBaseBackoffSeconds(),
                provider.getMaxBackoffSeconds(),
                provider.getConnectTimeoutMs(),
                provider.getReadTimeoutMs(),
                IntegrationHttpPolicy.DEFAULT_TOTAL_BUDGET_SECONDS,
                IntegrationHttpPolicy.DEFAULT_MAX_RESPONSE_BYTES,
                IntegrationHttpPolicy.DEFAULT_MAX_CONCURRENT_REQUESTS,
                provider.getRateLimitPerMinute()
        );
    }

    private Map<String, Object> parsePayload(byte[] plaintext) {
        try {
            Map<String, Object> parsed = jsonMapper.readValue(
                    plaintext,
                    new TypeReference<Map<String, Object>>() {
                    }
            );
            return parsed == null ? Map.of() : parsed;
        } catch (JacksonException exception) {
            throw new IllegalStateException("Stored integration credential payload cannot be decoded");
        }
    }
}
