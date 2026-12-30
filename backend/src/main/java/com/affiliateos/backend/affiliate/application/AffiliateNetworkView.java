package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.AffiliateNetwork;

import java.util.UUID;

public record AffiliateNetworkView(
        UUID id,
        String code,
        String name,
        String websiteUrl,
        String defaultCurrency,
        String status
) {
    public static AffiliateNetworkView from(AffiliateNetwork network) {
        return new AffiliateNetworkView(
                network.getId(),
                network.getCode(),
                network.getName(),
                network.getWebsiteUrl(),
                network.getDefaultCurrency(),
                network.getStatus().name()
        );
    }
}
