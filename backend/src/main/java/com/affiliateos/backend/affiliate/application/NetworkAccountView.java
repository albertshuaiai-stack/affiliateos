package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;

import java.time.Instant;
import java.util.UUID;

public record NetworkAccountView(
        UUID id,
        UUID networkId,
        String networkCode,
        String label,
        String externalAccountId,
        String status,
        String credentialStatus,
        String syncStatus,
        Instant createdAt,
        Instant updatedAt
) {
    public static NetworkAccountView from(
            NetworkAccount account,
            String networkCode,
            boolean credentialsConfigured
    ) {
        return new NetworkAccountView(
                account.getId(),
                account.getNetworkId(),
                networkCode,
                account.getLabel(),
                account.getExternalAccountId(),
                account.getStatus().name(),
                credentialsConfigured ? "CONFIGURED" : "NOT_CONFIGURED",
                account.getSyncStatus().name(),
                account.getCreatedAt(),
                account.getUpdatedAt()
        );
    }
}
