package com.affiliateos.backend.integration.application;

import java.time.Instant;

/**
 * Non-secret response of a credential PUT: never includes payload, ciphertext
 * or key material.
 */
public record CredentialView(
        String credentialKind,
        int version,
        String credentialStatus,
        Instant updatedAt
) {
}
