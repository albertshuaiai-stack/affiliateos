package com.affiliateos.backend.integration.web;

import jakarta.validation.constraints.NotNull;

import java.util.Map;

public record PutIntegrationCredentialRequest(
        @NotNull Map<String, Object> payload
) {
}
