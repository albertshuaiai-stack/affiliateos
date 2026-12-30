package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.integration.domain.IntegrationConnection;

/**
 * Read model of a connection: the entity plus provider display fields and the
 * derived credential status (CONFIGURED / MISSING / EXPIRED). Never contains
 * credential material.
 */
public record IntegrationConnectionView(
        IntegrationConnection connection,
        String providerCode,
        String providerName,
        String providerKind,
        String credentialStatus
) {
}
