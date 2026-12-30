package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.NetworkAccountView;

import java.time.Instant;
import java.util.UUID;

public record NetworkAccountResponse(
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
    public static NetworkAccountResponse from(NetworkAccountView view) {
        return new NetworkAccountResponse(
                view.id(),
                view.networkId(),
                view.networkCode(),
                view.label(),
                view.externalAccountId(),
                view.status(),
                view.credentialStatus(),
                view.syncStatus(),
                view.createdAt(),
                view.updatedAt()
        );
    }
}
