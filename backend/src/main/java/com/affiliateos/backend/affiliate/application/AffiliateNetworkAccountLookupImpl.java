package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.api.AffiliateNetworkAccountLookup;
import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class AffiliateNetworkAccountLookupImpl implements AffiliateNetworkAccountLookup {

    private final NetworkAccountRepository accountRepository;
    private final AffiliateNetworkRepository networkRepository;

    public AffiliateNetworkAccountLookupImpl(
            NetworkAccountRepository accountRepository,
            AffiliateNetworkRepository networkRepository
    ) {
        this.accountRepository = accountRepository;
        this.networkRepository = networkRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<NetworkAccountSnapshot> findById(UUID workspaceId, UUID networkAccountId) {
        return accountRepository.findByIdAndWorkspaceId(networkAccountId, workspaceId)
                .map(this::snapshot);
    }

    private NetworkAccountSnapshot snapshot(NetworkAccount account) {
        String code = networkRepository.findById(account.getNetworkId())
                .map(network -> network.getCode())
                .orElse(null);
        return new NetworkAccountSnapshot(
                account.getId(),
                account.getWorkspaceId(),
                account.getNetworkId(),
                code,
                account.getLabel(),
                account.getExternalAccountId(),
                account.getStatus() == null ? null : account.getStatus().name());
    }
}
