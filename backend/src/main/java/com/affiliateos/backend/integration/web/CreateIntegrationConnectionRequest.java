package com.affiliateos.backend.integration.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

public record CreateIntegrationConnectionRequest(
        @NotBlank @Size(max = 60) String providerCode,
        @NotBlank @Size(max = 120) String name,
        @Size(max = 255) String externalAccountId,
        Map<String, Object> config
) {
}
