package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.integration.domain.ConnectionStatus;
import com.affiliateos.backend.integration.domain.IntegrationConnection;
import com.affiliateos.backend.integration.domain.IntegrationProvider;
import com.affiliateos.backend.integration.infrastructure.IntegrationConnectionRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationCredentialRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationProviderRepository;
import com.affiliateos.backend.integration.support.IntegrationHttpException;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Manual management of integration connections (4.11 design §4.1/§6.1):
 * create, update, enable/disable and testConnection. Every write takes the
 * Workspace lock, re-checks the permission from the locked membership and
 * writes the successful-actions audit trail in the same transaction.
 */
@Service
public class IntegrationConnectionManagementService {

    private static final String RESOURCE_TYPE = "INTEGRATION_CONNECTION";
    private static final String ACTION_CREATED = "INTEGRATION_CONNECTION_CREATED";
    private static final String ACTION_UPDATED = "INTEGRATION_CONNECTION_UPDATED";
    private static final int MAX_NAME_LENGTH = 120;
    private static final int MAX_EXTERNAL_ACCOUNT_ID_LENGTH = 255;
    private static final int MAX_CONFIG_BYTES = 8 * 1024;
    private static final Set<String> AUTH_FAILURE_CODES = Set.of(
            "AUTH_FAILED",
            "FORBIDDEN",
            "CREDENTIAL_EXPIRED",
            "INVALID_CREDENTIALS",
            "SCOPE_MISSING"
    );

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final IntegrationConnectionRepository connectionRepository;
    private final IntegrationCredentialRepository credentialRepository;
    private final IntegrationProviderRepository providerRepository;
    private final IntegrationAdapterRegistry adapterRegistry;
    private final IntegrationContextFactory contextFactory;
    private final JsonMapper jsonMapper;

    public IntegrationConnectionManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            IntegrationConnectionRepository connectionRepository,
            IntegrationCredentialRepository credentialRepository,
            IntegrationProviderRepository providerRepository,
            IntegrationAdapterRegistry adapterRegistry,
            IntegrationContextFactory contextFactory,
            JsonMapper jsonMapper
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.connectionRepository = connectionRepository;
        this.credentialRepository = credentialRepository;
        this.providerRepository = providerRepository;
        this.adapterRegistry = adapterRegistry;
        this.contextFactory = contextFactory;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public IntegrationConnectionView createConnection(
            UUID actorUserId,
            UUID workspaceId,
            String providerCode,
            String name,
            String externalAccountId,
            Map<String, Object> config
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                IntegrationPermissions.MANAGE
        );

        String normalizedName = requireName(name);
        String normalizedExternalAccountId =
                normalizeExternalAccountId(externalAccountId);

        if (providerCode == null || providerCode.isBlank()) {
            throw new IntegrationProviderNotFoundException();
        }
        IntegrationProvider provider = providerRepository
                .findByCode(providerCode.trim())
                .filter(IntegrationProvider::isActive)
                .orElseThrow(IntegrationProviderNotFoundException::new);
        IntegrationAdapter adapter = adapterRegistry
                .find(provider.getCode())
                .orElseThrow(IntegrationAdapterNotAvailableException::new);

        Map<String, Object> normalizedConfig = normalizeConfig(config);
        adapter.validateConfig(normalizedConfig);

        if (connectionRepository.existsByWorkspaceIdAndProviderIdAndName(
                workspaceId,
                provider.getId(),
                normalizedName
        )) {
            throw new IntegrationDataConflictException();
        }
        if (normalizedExternalAccountId != null
                && connectionRepository.existsByWorkspaceIdAndProviderIdAndExternalAccountId(
                workspaceId,
                provider.getId(),
                normalizedExternalAccountId
        )) {
            throw new IntegrationDataConflictException();
        }

        IntegrationConnection connection = new IntegrationConnection(
                workspaceId,
                provider.getId(),
                normalizedName,
                normalizedExternalAccountId,
                normalizedConfig,
                actorUserId
        );
        connection = connectionRepository.saveAndFlush(connection);

        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_CREATED,
                RESOURCE_TYPE,
                connection.getId().toString(),
                connectionMetadata(provider.getCode(), connection)
        );

        return new IntegrationConnectionView(
                connection,
                provider.getCode(),
                provider.getName(),
                provider.getKind(),
                "MISSING"
        );
    }

    @Transactional
    public IntegrationConnectionView updateConnection(
            UUID actorUserId,
            UUID workspaceId,
            UUID connectionId,
            String name,
            String externalAccountId,
            Map<String, Object> config,
            String requestedStatus
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                IntegrationPermissions.MANAGE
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

        String newName = name == null ? connection.getName() : requireName(name);
        String newExternalAccountId = externalAccountId == null
                ? connection.getExternalAccountId()
                : normalizeExternalAccountId(externalAccountId);
        Map<String, Object> newConfig = config == null
                ? connection.getConfig()
                : normalizeConfig(config);
        if (config != null) {
            adapter.validateConfig(newConfig);
        }

        if (!newName.equals(connection.getName())
                && connectionRepository.existsByWorkspaceIdAndProviderIdAndName(
                workspaceId,
                provider.getId(),
                newName
        )) {
            throw new IntegrationDataConflictException();
        }
        if (newExternalAccountId != null
                && !newExternalAccountId.equals(connection.getExternalAccountId())
                && connectionRepository.existsByWorkspaceIdAndProviderIdAndExternalAccountId(
                workspaceId,
                provider.getId(),
                newExternalAccountId
        )) {
            throw new IntegrationDataConflictException();
        }

        connection.updateDetails(
                newName,
                newExternalAccountId,
                newConfig,
                actorUserId
        );

        if (requestedStatus != null) {
            ConnectionStatus target = parseManualStatus(requestedStatus);
            if (target == ConnectionStatus.ACTIVE) {
                if (connection.getStatus() != ConnectionStatus.ACTIVE) {
                    contextFactory.requireRequiredCredentials(
                            workspaceId,
                            connection,
                            adapter
                    );
                    connection.enable(actorUserId);
                }
            } else {
                connection.disable(actorUserId);
            }
        }

        connection = connectionRepository.saveAndFlush(connection);

        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_UPDATED,
                RESOURCE_TYPE,
                connection.getId().toString(),
                connectionMetadata(provider.getCode(), connection)
        );

        String credentialStatus = credentialRepository
                .existsByWorkspaceIdAndConnectionIdAndStatus(
                        workspaceId,
                        connection.getId(),
                        com.affiliateos.backend.integration.domain.CredentialStatus.ACTIVE
                ) ? "CONFIGURED" : "MISSING";
        return new IntegrationConnectionView(
                connection,
                provider.getCode(),
                provider.getName(),
                provider.getKind(),
                credentialStatus
        );
    }

    @Transactional
    public ConnectionTestResult testConnection(
            UUID actorUserId,
            UUID workspaceId,
            UUID connectionId
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                IntegrationPermissions.MANAGE
        );

        IntegrationConnection connection = connectionRepository
                .findByIdAndWorkspaceIdForUpdate(connectionId, workspaceId)
                .orElseThrow(IntegrationConnectionNotFoundException::new);
        IntegrationProvider provider = providerRepository
                .findById(connection.getProviderId())
                .orElseThrow(IntegrationProviderNotFoundException::new);
        IntegrationAdapter adapter = adapterRegistry.require(provider.getCode());
        if (!provider.capabilityEnabled("testConnection")) {
            throw new TestNotSupportedException();
        }

        contextFactory.requireRequiredCredentials(
                workspaceId,
                connection,
                adapter
        );

        ConnectionTestResult result;
        try {
            IntegrationContext context = contextFactory.buildContext(
                    workspaceId,
                    connection,
                    provider,
                    adapter
            );
            result = adapter.testConnection(context);
        } catch (IntegrationHttpException exception) {
            result = ConnectionTestResult.failure(exception.errorCode());
        } catch (RuntimeException exception) {
            result = ConnectionTestResult.failure("DATA_INTEGRITY_ERROR");
        }

        if (result.ok()) {
            connection.markSystemSuccess(actorUserId);
        } else if (AUTH_FAILURE_CODES.contains(result.errorCode())) {
            connection.markSystemError(
                    result.errorCode(),
                    "Connection test failed",
                    actorUserId
            );
        }
        connectionRepository.saveAndFlush(connection);
        return result;
    }

    private Map<String, Object> connectionMetadata(
            String providerCode,
            IntegrationConnection connection
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("providerCode", providerCode);
        metadata.put("name", connection.getName());
        metadata.put("status", connection.getStatus().name());
        if (connection.getExternalAccountId() != null) {
            metadata.put("externalAccountId", connection.getExternalAccountId());
        }
        return metadata;
    }

    private String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new InvalidIntegrationRequestException("Connection name is required.");
        }
        String trimmed = name.trim();
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new InvalidIntegrationRequestException(
                    "Connection name must not exceed 120 characters."
            );
        }
        return trimmed;
    }

    private String normalizeExternalAccountId(String externalAccountId) {
        if (externalAccountId == null) {
            return null;
        }
        String trimmed = externalAccountId.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_EXTERNAL_ACCOUNT_ID_LENGTH) {
            throw new InvalidIntegrationRequestException(
                    "externalAccountId must not exceed 255 characters."
            );
        }
        return trimmed;
    }

    private Map<String, Object> normalizeConfig(Map<String, Object> config) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        if (config != null) {
            for (Map.Entry<String, Object> entry : config.entrySet()) {
                if (entry.getKey() == null || entry.getKey().isBlank()) {
                    throw new InvalidIntegrationRequestException(
                            "Connection config contains an invalid field name."
                    );
                }
                normalized.put(entry.getKey(), entry.getValue());
            }
        }
        try {
            byte[] bytes = jsonMapper.writeValueAsBytes(normalized);
            if (bytes.length > MAX_CONFIG_BYTES) {
                throw new InvalidIntegrationRequestException(
                        "Connection config must not exceed 8 KiB."
                );
            }
        } catch (JacksonException exception) {
            throw new InvalidIntegrationRequestException(
                    "Connection config is not valid JSON."
            );
        }
        return normalized;
    }

    private ConnectionStatus parseManualStatus(String status) {
        String normalized = status == null ? "" : status.trim();
        if ("ACTIVE".equals(normalized)) {
            return ConnectionStatus.ACTIVE;
        }
        if ("DISABLED".equals(normalized)) {
            return ConnectionStatus.DISABLED;
        }
        throw new InvalidIntegrationRequestException(
                "status must be ACTIVE or DISABLED."
        );
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
