package com.affiliateos.backend.integration.web;

import com.affiliateos.backend.integration.domain.IntegrationProvider;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record IntegrationProviderResponse(
        UUID id,
        String code,
        String name,
        String kind,
        List<String> authTypes,
        Map<String, Object> capabilities
) {

    public static IntegrationProviderResponse from(IntegrationProvider provider) {
        return new IntegrationProviderResponse(
                provider.getId(),
                provider.getCode(),
                provider.getName(),
                provider.getKind(),
                provider.getAuthTypes(),
                provider.getCapabilities()
        );
    }
}
