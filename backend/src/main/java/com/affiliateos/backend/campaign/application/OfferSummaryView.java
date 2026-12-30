package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.affiliate.api.AffiliateOfferLookup;

import java.util.List;
import java.util.UUID;

public record OfferSummaryView(
        UUID offerId,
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
    public static OfferSummaryView from(AffiliateOfferLookup.OfferSnapshot offer) {
        return new OfferSummaryView(
                offer.offerId(),
                offer.name(),
                offer.externalOfferId(),
                offer.landingUrl(),
                offer.trackingUrl(),
                offer.countries(),
                offer.status(),
                offer.networkAccountId(),
                offer.networkCode(),
                offer.accountExternalAccountId()
        );
    }
}
