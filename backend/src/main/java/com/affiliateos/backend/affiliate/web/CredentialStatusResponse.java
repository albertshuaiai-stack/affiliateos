package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.CredentialStatusView;

import java.time.Instant;

public record CredentialStatusResponse(
        String credentialStatus,
        int credentialVersion,
        Instant updatedAt
) {
    public static CredentialStatusResponse from(CredentialStatusView view) {
        return new CredentialStatusResponse(
                view.credentialStatus(),
                view.credentialVersion(),
                view.updatedAt()
        );
    }
}
