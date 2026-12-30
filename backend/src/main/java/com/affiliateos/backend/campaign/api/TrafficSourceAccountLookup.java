package com.affiliateos.backend.campaign.api;

import java.util.Optional;
import java.util.UUID;

/** Read-only port for registered traffic source accounts (4.6 attribution scope checks, R3-01). */
public interface TrafficSourceAccountLookup {

    Optional<AccountSnapshot> findAccount(UUID workspaceId, String trafficSource, String externalAccountId);

    /** Integration-token lookup (SHA-256 hex of the account push token); global unique hash. */
    Optional<AccountSnapshot> findByPushTokenHash(String pushTokenHash);

    record AccountSnapshot(
            UUID accountId,
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String status,
            String currency,
            String timezone,
            boolean adsPushEnabled
    ) {
    }
}
