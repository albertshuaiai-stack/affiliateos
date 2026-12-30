package com.affiliateos.backend.affiliate.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only port of the affiliate module for other modules (4.4 campaign reads
 * offers / network accounts without touching affiliate internals).
 */
public interface AffiliateOfferLookup {

    Optional<OfferSnapshot> findOffer(UUID workspaceId, UUID offerId);

    record OfferSnapshot(
            UUID offerId,
            UUID workspaceId,
            String name,
            String externalOfferId,
            String landingUrl,
            String trackingUrl,
            List<String> countries,
            String status,
            UUID networkAccountId,
            String networkCode,
            String accountExternalAccountId
    ) {
    }
}
