package com.affiliateos.backend.identity.application;


import java.util.Objects;

/**
 * Safe default provider for environments without a configured email provider.
 *
 * It deliberately never reports successful delivery.
 */
public class MockEmailProvider implements EmailProvider {

    @Override
    public EmailDeliveryResult send(EmailMessage message) {
        Objects.requireNonNull(message, "Email message cannot be null");

        return EmailDeliveryResult.transientFailure(
                "EMAIL_PROVIDER_NOT_CONFIGURED"
        );
    }
}
