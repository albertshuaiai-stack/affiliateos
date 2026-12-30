package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.NetworkAccountCredential;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountCredentialRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

@Service
public class NetworkAccountCredentialService {

    private static final String RESOURCE_TYPE = "NETWORK_ACCOUNT";
    private static final String ACTION_SET = "AFFILIATE_ACCOUNT_CREDENTIALS_SET";
    private static final String ACTION_DELETED = "AFFILIATE_ACCOUNT_CREDENTIALS_DELETED";
    private static final int CREDENTIAL_SCHEMA_VERSION = 1;
    private static final int MAX_PAYLOAD_BYTES = 16 * 1024;
    private static final int MAX_KEYS = 32;
    private static final int MAX_KEY_LENGTH = 64;
    private static final int MAX_STRING_VALUE_LENGTH = 4096;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final NetworkAccountRepository accountRepository;
    private final NetworkAccountCredentialRepository credentialRepository;
    private final AffiliateCredentialEncryptor encryptor;
    private final JsonMapper jsonMapper;

    public NetworkAccountCredentialService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            NetworkAccountRepository accountRepository,
            NetworkAccountCredentialRepository credentialRepository,
            AffiliateCredentialEncryptor encryptor,
            JsonMapper jsonMapper
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.accountRepository = accountRepository;
        this.credentialRepository = credentialRepository;
        this.encryptor = encryptor;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public CredentialStatusView putCredentials(
            UUID workspaceId,
            UUID actorUserId,
            UUID accountId,
            Map<String, Object> credentials
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                AffiliatePermissions.CREDENTIALS_MANAGE
        );

        NetworkAccount account = accountRepository
                .findByIdAndWorkspaceIdForUpdate(accountId, workspaceId)
                .orElseThrow(NetworkAccountNotFoundException::new);
        UUID lockedAccountId = account.getId();

        byte[] plaintext = serializeValidatedPayload(credentials);
        AffiliateCredentialEncryptor.EncryptedCredential encrypted = encryptor.encrypt(
                workspaceId,
                lockedAccountId,
                CREDENTIAL_SCHEMA_VERSION,
                plaintext
        );

        NetworkAccountCredential credential = credentialRepository
                .findByAccountIdAndWorkspaceId(lockedAccountId, workspaceId)
                .map(existing -> {
                    existing.replacePayload(
                            encrypted.ciphertext(),
                            encrypted.nonce(),
                            encrypted.keyVersion(),
                            CREDENTIAL_SCHEMA_VERSION,
                            actorUserId
                    );
                    return existing;
                })
                .orElseGet(() -> NetworkAccountCredential.create(
                        lockedAccountId,
                        encrypted.ciphertext(),
                        encrypted.nonce(),
                        encrypted.keyVersion(),
                        CREDENTIAL_SCHEMA_VERSION,
                        actorUserId
                ));

        credential = credentialRepository.saveAndFlush(credential);
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_SET,
                RESOURCE_TYPE,
                lockedAccountId.toString(),
                Map.of("credentialVersion", credential.getCredentialVersion())
        );

        return new CredentialStatusView(
                "CONFIGURED",
                credential.getCredentialVersion(),
                credential.getUpdatedAt()
        );
    }

    @Transactional
    public void deleteCredentials(
            UUID workspaceId,
            UUID actorUserId,
            UUID accountId
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                AffiliatePermissions.CREDENTIALS_MANAGE
        );

        NetworkAccount account = accountRepository
                .findByIdAndWorkspaceIdForUpdate(accountId, workspaceId)
                .orElseThrow(NetworkAccountNotFoundException::new);
        UUID lockedAccountId = account.getId();

        credentialRepository.findByAccountIdAndWorkspaceId(lockedAccountId, workspaceId)
                .ifPresent(credential -> {
                    credentialRepository.delete(credential);
                    credentialRepository.flush();
                    auditLogService.recordSuccess(
                            actorUserId,
                            workspaceId,
                            ACTION_DELETED,
                            RESOURCE_TYPE,
                            lockedAccountId.toString(),
                            Map.of()
                    );
                });
    }

    private byte[] serializeValidatedPayload(Map<String, Object> credentials) {
        if (credentials == null || credentials.isEmpty()) {
            throw new AffiliateValidationException(
                    "Credentials payload must be a non-empty JSON object.");
        }
        if (credentials.size() > MAX_KEYS) {
            throw new AffiliateValidationException(
                    "Credentials payload must not contain more than 32 fields.");
        }
        for (Map.Entry<String, Object> entry : credentials.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (key == null || key.isBlank() || key.length() > MAX_KEY_LENGTH) {
                throw new AffiliateValidationException(
                        "Credentials payload contains an invalid field name.");
            }
            if (value instanceof String stringValue) {
                if (stringValue.length() > MAX_STRING_VALUE_LENGTH) {
                    throw new AffiliateValidationException(
                            "Credentials payload contains a value that is too long.");
                }
            } else if (value instanceof Number number) {
                if (number instanceof Double doubleValue
                        && (doubleValue.isNaN() || doubleValue.isInfinite())) {
                    throw new AffiliateValidationException(
                            "Credentials payload contains an invalid number.");
                }
            } else if (!(value instanceof Boolean)) {
                throw new AffiliateValidationException(
                        "Credentials payload values must be strings, numbers or booleans.");
            }
        }
        try {
            byte[] bytes = jsonMapper.writeValueAsBytes(credentials);
            if (bytes.length > MAX_PAYLOAD_BYTES) {
                throw new AffiliateValidationException(
                        "Credentials payload must not exceed 16 KiB.");
            }
            return bytes;
        } catch (JacksonException exception) {
            throw new AffiliateValidationException(
                    "Credentials payload is not valid JSON.");
        }
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
