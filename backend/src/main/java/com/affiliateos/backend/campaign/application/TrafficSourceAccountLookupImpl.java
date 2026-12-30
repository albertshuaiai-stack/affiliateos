package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.api.TrafficSourceAccountLookup;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceAccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class TrafficSourceAccountLookupImpl implements TrafficSourceAccountLookup {

    private final TrafficSourceAccountRepository accountRepository;

    public TrafficSourceAccountLookupImpl(TrafficSourceAccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AccountSnapshot> findAccount(UUID workspaceId, String trafficSource, String externalAccountId) {
        return accountRepository.findByWorkspaceIdAndTrafficSourceAndExternalAccountId(
                        workspaceId, trafficSource, externalAccountId)
                .map(TrafficSourceAccountLookupImpl::snapshot);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AccountSnapshot> findByPushTokenHash(String pushTokenHash) {
        if (pushTokenHash == null || pushTokenHash.isBlank()) {
            return Optional.empty();
        }
        return accountRepository.findByPushTokenHash(pushTokenHash).map(TrafficSourceAccountLookupImpl::snapshot);
    }

    private static AccountSnapshot snapshot(TrafficSourceAccount account) {
        return new AccountSnapshot(
                account.getId(),
                account.getWorkspaceId(),
                account.getTrafficSource(),
                account.getExternalAccountId(),
                account.getStatus().name(),
                account.getCurrency(),
                account.getTimezone(),
                account.isAdsPushEnabled());
    }
}
