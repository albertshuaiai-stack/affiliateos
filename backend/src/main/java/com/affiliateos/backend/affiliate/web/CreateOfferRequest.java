package com.affiliateos.backend.affiliate.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record CreateOfferRequest(
        @NotNull
        UUID programId,
        @NotBlank
        @Size(max = 200)
        String name,
        @Size(max = 255)
        String externalOfferId,
        @Size(max = 4000)
        String description,
        @NotBlank
        @Size(max = 2048)
        String landingUrl,
        @NotBlank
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
