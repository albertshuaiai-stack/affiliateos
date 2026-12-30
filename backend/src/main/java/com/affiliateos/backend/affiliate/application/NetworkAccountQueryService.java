package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.AffiliateNetwork;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.NetworkAccountStatus;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountCredentialRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class NetworkAccountQueryService {

    private final NetworkAccountRepository accountRepository;
    private final NetworkAccountCredentialRepository credentialRepository;
    private final AffiliateNetworkRepository networkRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public NetworkAccountQueryService(
            NetworkAccountRepository accountRepository,
            NetworkAccountCredentialRepository credentialRepository,
            AffiliateNetworkRepository networkRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.accountRepository = accountRepository;
        this.credentialRepository = credentialRepository;
        this.networkRepository = networkRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public Page<NetworkAccountView> listAccounts(
            UUID workspaceId,
            UUID actorUserId,
            int page,
            int size,
            UUID networkId,
            String status
    ) {
        authorizationService.requirePermission(
                actorUserId,
                workspaceId,
                AffiliatePermissions.READ
        );
        validatePagination(page, size);

        NetworkAccountStatus filter = parseStatus(status);
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))
        );

        Page<NetworkAccount> accounts;
        if (networkId != null && filter != null) {
            accounts = accountRepository.findAllByWorkspaceIdAndNetworkIdAndStatus(
                    workspaceId, networkId, filter, pageable);
        } else if (networkId != null) {
            accounts = accountRepository.findAllByWorkspaceIdAndNetworkId(workspaceId, networkId, pageable);
        } else if (filter != null) {
            accounts = accountRepository.findAllByWorkspaceIdAndStatus(workspaceId, filter, pageable);
        } else {
            accounts = accountRepository.findAllByWorkspaceId(workspaceId, pageable);
        }

        Map<UUID, String> networkCodes = networkCodes();
        List<UUID> accountIds = accounts.getContent().stream().map(NetworkAccount::getId).toList();
        Set<UUID> withCredentials = accountIds.isEmpty()
                ? Set.of()
                : credentialRepository.findExistingAccountIds(accountIds, workspaceId);

        return accounts.map(account -> NetworkAccountView.from(
                account,
                networkCodes.getOrDefault(account.getNetworkId(), ""),
                withCredentials.contains(account.getId())
        ));
    }

    @Transactional(readOnly = true)
    public NetworkAccountView getAccount(
            UUID workspaceId,
            UUID actorUserId,
            UUID accountId
    ) {
        authorizationService.requirePermission(
                actorUserId,
                workspaceId,
                AffiliatePermissions.READ
        );

        NetworkAccount account = accountRepository.findByIdAndWorkspaceId(accountId, workspaceId)
                .orElseThrow(NetworkAccountNotFoundException::new);
        String networkCode = networkRepository.findById(account.getNetworkId())
                .map(AffiliateNetwork::getCode)
                .orElse("");
        boolean credentialsConfigured =
                credentialRepository.existsByAccountIdAndWorkspaceId(accountId, workspaceId);
        return NetworkAccountView.from(account, networkCode, credentialsConfigured);
    }

    static void validatePagination(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new AffiliateValidationException(
                    "Page must be non-negative and size must be between 1 and 100.");
        }
    }

    static NetworkAccountStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return NetworkAccountStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AffiliateValidationException("Status filter is invalid.");
        }
    }

    private Map<UUID, String> networkCodes() {
        return networkRepository.findAll().stream()
                .collect(Collectors.toMap(AffiliateNetwork::getId, AffiliateNetwork::getCode));
    }
}
