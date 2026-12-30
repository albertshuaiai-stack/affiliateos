package com.affiliateos.backend.affiliate.application;

import java.time.Instant;

public record CredentialStatusView(
        String credentialStatus,
        int credentialVersion,
        Instant updatedAt
) {
}
