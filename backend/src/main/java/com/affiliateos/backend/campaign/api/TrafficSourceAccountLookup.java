package com.affiliateos.backend.campaign.api;

import java.util.Optional;
import java.util.UUID;

/** Read-only port for registered traffic source accounts (4.6 attribution scope checks, R3-01). */
public interface TrafficSourceAccountLookup {

    Optional<AccountSnapshot> findAccount(UUID workspaceId, String trafficSource, String externalAccountId);

    record AccountSnapshot(
            UUID accountId,
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String status,
            String currency,
            String timezone
    ) {
    }
}
