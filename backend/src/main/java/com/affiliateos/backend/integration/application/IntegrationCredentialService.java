package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.integration.domain.ConnectionStatus;
import com.affiliateos.backend.integration.domain.CredentialStatus;
import com.affiliateos.backend.integration.domain.IntegrationConnection;
import com.affiliateos.backend.integration.domain.IntegrationCredential;
import com.affiliateos.backend.integration.domain.IntegrationProvider;
import com.affiliateos.backend.integration.infrastructure.IntegrationConnectionRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationCredentialRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationProviderRepository;
import com.affiliateos.backend.integration.support.IntegrationCredentialEncryptor;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Write-only credential vault API (4.11 design §4.1/§7):
 * {@code PUT .../credentials/{kind}} stores a new encrypted version and
 * revokes the previous ACTIVE version; {@code DELETE .../credentials/{kind}}
 * revokes the ACTIVE version and disables an ACTIVE connection. Responses,
 * audit metadata and logs never contain payload, ciphertext or key material.
 */
@Service
public class IntegrationCredentialService {

    private static final String RESOURCE_TYPE = "INTEGRATION_CONNECTION";
    private static final String ACTION_SET = "INTEGRATION_CREDENTIAL_SET";
    private static final String ACTION_REVOKED = "INTEGRATION_CREDENTIAL_REVOKED";
    private static final int CREDENTIAL_SCHEMA_VERSION = 1;
    private static final int MAX_PAYLOAD_BYTES = 16 * 1024;
    private static final int MAX_KEYS = 50;
    private static final int MAX_KEY_LENGTH = 64;
    private static final int MAX_VALUE_LENGTH = 4096;
    private static final int MAX_DEPTH = 3;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final IntegrationConnectionRepository connectionRepository;
    private final IntegrationCredentialRepository credentialRepository;
    private final IntegrationProviderRepository providerRepository;
    private final IntegrationAdapterRegistry adapterRegistry;
    private final IntegrationCredentialEncryptor encryptor;
    private final JsonMapper jsonMapper;

    public IntegrationCredentialService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            IntegrationConnectionRepository connectionRepository,
            IntegrationCredentialRepository credentialRepository,
            IntegrationProviderRepository providerRepository,
            IntegrationAdapterRegistry adapterRegistry,
            IntegrationCredentialEncryptor encryptor,
            JsonMapper jsonMapper
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.connectionRepository = connectionRepository;
        this.credentialRepository = credentialRepository;
        this.providerRepository = providerRepository;
        this.adapterRegistry = adapterRegistry;
        this.encryptor = encryptor;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public CredentialView putCredential(
            UUID actorUserId,
            UUID workspaceId,
            UUID connectionId,
            String credentialKind,
            Map<String, Object> payload
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                IntegrationPermissions.CREDENTIALS_MANAGE
        );

        IntegrationConnection connection = connectionRepository
                .findByIdAndWorkspaceIdForUpdate(connectionId, workspaceId)
                .orElseThrow(IntegrationConnectionNotFoundException::new);
        IntegrationProvider provider = providerRepository
                .findById(connection.getProviderId())
                .orElseThrow(IntegrationProviderNotFoundException::new);
        IntegrationAdapter adapter = adapterRegistry
                .find(provider.getCode())
                .orElseThrow(IntegrationAdapterNotAvailableException::new);

        String kind = credentialKind == null ? "" : credentialKind.trim();
        if (!adapter.credentialKinds().contains(kind)) {
            throw new InvalidIntegrationRequestException(
                    "Unsupported credential kind for this provider."
            );
        }

        validatePayloadShape(payload);
        adapter.validateCredentialPayload(kind, payload);

        byte[] plaintext;
        try {
            plaintext = jsonMapper.writeValueAsBytes(payload);
        } catch (JacksonException exception) {
            throw new InvalidIntegrationRequestException(
                    "Credential payload is not valid JSON."
            );
        }
        if (plaintext.length > MAX_PAYLOAD_BYTES) {
            throw new InvalidIntegrationRequestException(
                    "Credential payload must not exceed 16 KiB."
            );
        }

        IntegrationCredentialEncryptor.EncryptedCredential encrypted =
                encryptor.encrypt(
                        workspaceId,
                        connection.getId(),
                        kind,
                        CREDENTIAL_SCHEMA_VERSION,
                        plaintext
                );

        List<IntegrationCredential> existing = credentialRepository
                .findAllByWorkspaceIdAndConnectionIdAndCredentialKindOrderByVersionDesc(
                        workspaceId,
                        connection.getId(),
                        kind
                );
        int nextVersion = existing.isEmpty()
                ? 1
                : existing.get(0).getVersion() + 1;
        for (IntegrationCredential credential : existing) {
            if (credential.getStatus() == CredentialStatus.ACTIVE) {
                credential.revoke(actorUserId);
            }
        }
        if (!existing.isEmpty()) {
            credentialRepository.saveAllAndFlush(existing);
        }

        IntegrationCredential created = credentialRepository.saveAndFlush(
                new IntegrationCredential(
                        workspaceId,
                        connection.getId(),
                        kind,
                        CREDENTIAL_SCHEMA_VERSION,
                        encrypted.ciphertext(),
                        encrypted.nonce(),
                        encrypted.keyVersion(),
                        nextVersion,
                        null,
                        actorUserId
                )
        );

        if (connection.getStatus() == ConnectionStatus.ERROR) {
            connection.markSystemSuccess(actorUserId);
            connectionRepository.saveAndFlush(connection);
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("providerCode", provider.getCode());
        metadata.put("credentialKind", kind);
        metadata.put("version", nextVersion);
        metadata.put("source", "MANUAL");
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_SET,
                RESOURCE_TYPE,
                connection.getId().toString(),
                metadata
        );

        return new CredentialView(
                kind,
                created.getVersion(),
                "CONFIGURED",
                created.getUpdatedAt()
        );
    }

    @Transactional
    public void deleteCredential(
            UUID actorUserId,
            UUID workspaceId,
            UUID connectionId,
            String credentialKind
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                IntegrationPermissions.CREDENTIALS_MANAGE
        );

        IntegrationConnection connection = connectionRepository
                .findByIdAndWorkspaceIdForUpdate(connectionId, workspaceId)
                .orElseThrow(IntegrationConnectionNotFoundException::new);
        IntegrationProvider provider = providerRepository
                .findById(connection.getProviderId())
                .orElseThrow(IntegrationProviderNotFoundException::new);
        adapterRegistry.require(provider.getCode());

        String kind = credentialKind == null ? "" : credentialKind.trim();
        IntegrationCredential active = credentialRepository
                .findFirstByWorkspaceIdAndConnectionIdAndCredentialKindAndStatusOrderByVersionDesc(
                        workspaceId,
                        connection.getId(),
                        kind,
                        CredentialStatus.ACTIVE
                )
                .orElseThrow(IntegrationCredentialNotFoundException::new);

        active.revoke(actorUserId);
        credentialRepository.saveAndFlush(active);

        if (connection.getStatus() == ConnectionStatus.ACTIVE) {
            connection.disable(actorUserId);
            connectionRepository.saveAndFlush(connection);
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("providerCode", provider.getCode());
        metadata.put("credentialKind", kind);
        metadata.put("version", active.getVersion());
        metadata.put("source", "MANUAL");
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_REVOKED,
                RESOURCE_TYPE,
                connection.getId().toString(),
                metadata
        );
    }

    private void validatePayloadShape(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            throw new InvalidIntegrationRequestException(
                    "Credential payload must be a non-empty JSON object."
            );
        }
        if (payload.size() > MAX_KEYS) {
            throw new InvalidIntegrationRequestException(
                    "Credential payload must not contain more than 50 fields."
            );
        }
        validateValue(payload, 1);
    }

    private void validateValue(Object value, int depth) {
        if (depth > MAX_DEPTH) {
            throw new InvalidIntegrationRequestException(
                    "Credential payload is nested too deeply."
            );
        }
        if (value == null) {
            throw new InvalidIntegrationRequestException(
                    "Credential payload must not contain null values."
            );
        }
        if (value instanceof String stringValue) {
            if (stringValue.length() > MAX_VALUE_LENGTH) {
                throw new InvalidIntegrationRequestException(
                        "Credential payload contains a value that is too long."
                );
            }
            return;
        }
        if (value instanceof Number number) {
            if (number instanceof Double doubleValue
                    && (doubleValue.isNaN() || doubleValue.isInfinite())) {
                throw new InvalidIntegrationRequestException(
                        "Credential payload contains an invalid number."
                );
            }
            return;
        }
        if (value instanceof Boolean) {
            return;
        }
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)
                        || key.isBlank()
                        || key.length() > MAX_KEY_LENGTH) {
                    throw new InvalidIntegrationRequestException(
                            "Credential payload contains an invalid field name."
                    );
                }
                validateValue(entry.getValue(), depth + 1);
            }
            return;
        }
        if (value instanceof List<?> list) {
            for (Object item : list) {
                validateValue(item, depth + 1);
            }
            return;
        }
        throw new InvalidIntegrationRequestException(
                "Credential payload contains an unsupported value type."
        );
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
