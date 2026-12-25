package com.affiliateos.backend.identity.application;

import java.util.Objects;

/**
 * Immutable, fully composed email message.
 *
 * Sender identity is intentionally managed by the provider configuration.
 */
public record EmailMessage(
        String recipient,
        String subject,
        String textBody,
        String htmlBody
) {

    public EmailMessage {
        recipient = requireNonBlank(recipient, "recipient");
        subject = requireNonBlank(subject, "subject");
        textBody = requireNonBlank(textBody, "textBody");
    }

    private static String requireNonBlank(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");

        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }

        return value;
    }
}
