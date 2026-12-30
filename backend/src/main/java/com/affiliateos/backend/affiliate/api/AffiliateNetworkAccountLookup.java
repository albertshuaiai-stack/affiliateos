package com.affiliateos.backend.affiliate.api;

import java.util.Optional;
import java.util.UUID;

/** Read-only port for network accounts (4.6 postback token resolution). */
public interface AffiliateNetworkAccountLookup {

    Optional<NetworkAccountSnapshot> findById(UUID workspaceId, UUID networkAccountId);

    record NetworkAccountSnapshot(
            UUID networkAccountId,
            UUID workspaceId,
            UUID networkId,
            String networkCode,
            String label,
            String externalAccountId,
            String status
    ) {
    }
}
