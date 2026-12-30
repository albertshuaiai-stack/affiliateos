package com.affiliateos.backend.integration.web;

import com.affiliateos.backend.integration.application.IntegrationConnectionView;
import com.affiliateos.backend.integration.domain.IntegrationConnection;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Connection projection. Contains non-secret config and the derived
 * credential status only; credential material is never present.
 */
public record IntegrationConnectionResponse(
        UUID id,
        String providerCode,
        String providerName,
        String providerKind,
        String name,
        String externalAccountId,
        Map<String, Object> config,
        String status,
        String credentialStatus,
        Instant lastAttemptAt,
        Instant lastSuccessAt,
        String lastErrorCode,
        String lastErrorSummary,
        Instant createdAt,
        Instant updatedAt
) {

    public static IntegrationConnectionResponse from(IntegrationConnectionView view) {
        IntegrationConnection connection = view.connection();
        return new IntegrationConnectionResponse(
                connection.getId(),
                view.providerCode(),
                view.providerName(),
                view.providerKind(),
                connection.getName(),
                connection.getExternalAccountId(),
                connection.getConfig(),
                connection.getStatus().name(),
                view.credentialStatus(),
                connection.getLastAttemptAt(),
                connection.getLastSuccessAt(),
                connection.getLastErrorCode(),
                connection.getLastErrorSummary(),
                connection.getCreatedAt(),
                connection.getUpdatedAt()
        );
    }
}
