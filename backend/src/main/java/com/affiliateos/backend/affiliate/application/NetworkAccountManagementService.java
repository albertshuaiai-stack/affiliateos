package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.AffiliateNetwork;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.NetworkAccountStatus;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountCredentialRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class NetworkAccountManagementService {

    private static final String ADAPTER_VERSION = "v1";
    private static final String RESOURCE_TYPE = "NETWORK_ACCOUNT";
    private static final String ACTION_CREATED = "AFFILIATE_NETWORK_ACCOUNT_CREATED";
    private static final String ACTION_UPDATED = "AFFILIATE_NETWORK_ACCOUNT_UPDATED";

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final NetworkAccountRepository accountRepository;
    private final AffiliateNetworkRepository networkRepository;
    private final NetworkAccountCredentialRepository credentialRepository;

    public NetworkAccountManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            NetworkAccountRepository accountRepository,
            AffiliateNetworkRepository networkRepository,
            NetworkAccountCredentialRepository credentialRepository
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.accountRepository = accountRepository;
        this.networkRepository = networkRepository;
        this.credentialRepository = credentialRepository;
    }

    @Transactional
    public NetworkAccountView createAccount(
            UUID workspaceId,
            UUID actorUserId,
            UUID networkId,
            String label,
            String externalAccountId
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                AffiliatePermissions.MANAGE
        );

        AffiliateNetwork network = networkRepository.findById(networkId)
                .orElseThrow(AffiliateNetworkNotFoundException::new);
        if (network.getStatus() != com.affiliateos.backend.affiliate.domain.AffiliateNetworkStatus.ACTIVE) {
            throw new InvalidAffiliateStateException();
        }

        NetworkAccount account = NetworkAccount.create(
                workspaceId,
                networkId,
                label,
                externalAccountId,
                network.getCode(),
                ADAPTER_VERSION,
                actorUserId
        );
        accountRepository.saveAndFlush(account);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("networkCode", network.getCode());
        if (account.getExternalAccountId() != null) {
            metadata.put("externalAccountId", account.getExternalAccountId());
        }
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_CREATED,
                RESOURCE_TYPE,
                account.getId().toString(),
                metadata
        );

        return NetworkAccountView.from(account, network.getCode(), false);
    }

    @Transactional
    public NetworkAccountView updateAccount(
            UUID workspaceId,
            UUID actorUserId,
            UUID accountId,
            String label,
            String externalAccountId,
            String status
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                AffiliatePermissions.MANAGE
        );

        NetworkAccount account = accountRepository
                .findByIdAndWorkspaceIdForUpdate(accountId, workspaceId)
                .orElseThrow(NetworkAccountNotFoundException::new);

        List<String> changes = new ArrayList<>();

        if (label != null) {
            String normalizedLabel = label.trim();
            if (normalizedLabel.isEmpty()) {
                throw new AffiliateValidationException("Account label cannot be blank.");
            }
            if (normalizedLabel.length() > 120) {
                throw new AffiliateValidationException("Account label exceeds 120 characters.");
            }
            if (!normalizedLabel.equals(account.getLabel())) {
                account.changeLabel(normalizedLabel);
                changes.add("label");
            }
        }

        if (externalAccountId != null) {
            String normalizedExternal = externalAccountId.trim();
            if (normalizedExternal.length() > 255) {
                throw new AffiliateValidationException("externalAccountId exceeds 255 characters.");
            }
            String nextExternal = normalizedExternal.isEmpty() ? null : normalizedExternal;
            if (!Objects.equals(nextExternal, account.getExternalAccountId())) {
                account.changeExternalAccountId(nextExternal);
                changes.add("external_account_id");
            }
        }

        if (status != null) {
            NetworkAccountStatus nextStatus = parseStatus(status);
            if (nextStatus != account.getStatus()) {
                account.changeStatus(nextStatus);
                changes.add("status");
            }
        }

        String networkCode = networkRepository.findById(account.getNetworkId())
                .map(AffiliateNetwork::getCode)
                .orElse("");
        boolean credentialsConfigured =
                credentialRepository.existsByAccountIdAndWorkspaceId(accountId, workspaceId);

        if (changes.isEmpty()) {
            return NetworkAccountView.from(account, networkCode, credentialsConfigured);
        }

        accountRepository.saveAndFlush(account);
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_UPDATED,
                RESOURCE_TYPE,
                accountId.toString(),
                Map.of("changes", changes)
        );

        return NetworkAccountView.from(account, networkCode, credentialsConfigured);
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
    }

    private static NetworkAccountStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            throw new AffiliateValidationException("Status filter is invalid.");
        }
        try {
            return NetworkAccountStatus.valueOf(rawStatus.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException("Status filter is invalid.");
        }
    }
}
