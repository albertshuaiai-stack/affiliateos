package com.affiliateos.backend.integration.web;

import com.affiliateos.backend.integration.application.CredentialView;

import java.time.Instant;

public record CredentialResponse(
        String credentialKind,
        int version,
        String credentialStatus,
        Instant updatedAt
) {

    public static CredentialResponse from(CredentialView view) {
        return new CredentialResponse(
                view.credentialKind(),
                view.version(),
                view.credentialStatus(),
                view.updatedAt()
        );
    }
}
