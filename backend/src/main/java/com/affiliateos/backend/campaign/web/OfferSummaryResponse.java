package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.OfferSummaryView;

import java.util.List;
import java.util.UUID;

public record OfferSummaryResponse(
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
    public static OfferSummaryResponse from(OfferSummaryView view) {
        if (view == null) {
            return null;
        }
        return new OfferSummaryResponse(
                view.offerId(), view.name(), view.externalOfferId(), view.landingUrl(), view.trackingUrl(),
                view.countries(), view.status(), view.networkAccountId(), view.networkCode(),
                view.accountExternalAccountId());
    }
}
