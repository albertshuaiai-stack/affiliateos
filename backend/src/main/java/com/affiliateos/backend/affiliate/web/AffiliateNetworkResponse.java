package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.domain.AffiliateNetwork;

import java.util.UUID;

public record AffiliateNetworkResponse(
        UUID id,
        String code,
        String name,
        String websiteUrl,
        String defaultCurrency,
        String status
) {
    public static AffiliateNetworkResponse from(AffiliateNetwork network) {
        return new AffiliateNetworkResponse(
                network.getId(),
                network.getCode(),
                network.getName(),
                network.getWebsiteUrl(),
                network.getDefaultCurrency(),
                network.getStatus().name()
        );
    }
}
