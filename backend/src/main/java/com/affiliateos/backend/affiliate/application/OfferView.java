package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.Offer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OfferView(
        UUID id,
        UUID programId,
        UUID networkAccountId,
        String externalOfferId,
        String name,
        String description,
        String landingUrl,
        String trackingUrl,
        String termsUrl,
        List<String> countries,
        String category,
        String currency,
        String status,
        String source,
        Instant lastSyncedAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static OfferView from(Offer offer, UUID networkAccountId) {
        return new OfferView(
                offer.getId(),
                offer.getProgramId(),
                networkAccountId,
                offer.getExternalOfferId(),
                offer.getName(),
                offer.getDescription(),
                offer.getLandingUrl(),
                offer.getTrackingUrl(),
                offer.getTermsUrl(),
                offer.getCountries(),
                offer.getCategory(),
                offer.getCurrency(),
                offer.getStatus().name(),
                offer.getSource().name(),
                offer.getLastSyncedAt(),
                offer.getCreatedAt(),
                offer.getUpdatedAt()
        );
    }
}
