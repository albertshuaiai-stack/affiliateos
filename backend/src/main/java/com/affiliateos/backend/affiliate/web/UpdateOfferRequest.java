package com.affiliateos.backend.affiliate.web;

import jakarta.validation.constraints.Size;

import java.util.List;

public record UpdateOfferRequest(
        @Size(max = 255)
        String externalOfferId,
        @Size(max = 200)
        String name,
        @Size(max = 4000)
        String description,
        @Size(max = 2048)
        String landingUrl,
        @Size(max = 2048)
        String trackingUrl,
        @Size(max = 2048)
        String termsUrl,
        List<String> countries,
        @Size(max = 80)
        String category,
        String currency,
        String status
) {
}
