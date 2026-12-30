package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.AffiliateNetworkView;

import java.util.UUID;

public record AffiliateNetworkResponse(
        UUID id,
        String code,
        String name,
        String websiteUrl,
        String defaultCurrency,
        String status
) {
    public static AffiliateNetworkResponse from(AffiliateNetworkView network) {
        return new AffiliateNetworkResponse(
                network.id(),
                network.code(),
                network.name(),
                network.websiteUrl(),
                network.defaultCurrency(),
                network.status()
        );
    }
}
