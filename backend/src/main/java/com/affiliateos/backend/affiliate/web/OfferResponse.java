package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.OfferView;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OfferResponse(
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
    public static OfferResponse from(OfferView view) {
        return new OfferResponse(
                view.id(),
                view.programId(),
                view.networkAccountId(),
                view.externalOfferId(),
                view.name(),
                view.description(),
                view.landingUrl(),
                view.trackingUrl(),
                view.termsUrl(),
                view.countries(),
                view.category(),
                view.currency(),
                view.status(),
                view.source(),
                view.lastSyncedAt(),
                view.createdAt(),
                view.updatedAt()
        );
    }
}
