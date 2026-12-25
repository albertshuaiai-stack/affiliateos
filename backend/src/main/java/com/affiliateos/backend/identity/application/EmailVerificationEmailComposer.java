package com.affiliateos.backend.identity.application;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Composes verification emails from the outbox recipient and raw token.
 *
 * This component does not access persistence or invoke an email provider.
 */
@Component
public class EmailVerificationEmailComposer {

    private static final String SUBJECT = "Verify your email address";

    private static final String TEXT_INTRODUCTION =
            "Please verify your email address by opening the following link:";

    private static final String HTML_INTRODUCTION =
            "Please verify your email address by clicking the link below.";

    private final EmailVerificationProperties properties;

    public EmailVerificationEmailComposer(
            EmailVerificationProperties properties
    ) {
        this.properties = Objects.requireNonNull(
                properties,
                "Email verification properties cannot be null"
        );
    }

    public EmailMessage compose(String recipient, String rawToken) {
        Objects.requireNonNull(recipient, "Recipient cannot be null");
        Objects.requireNonNull(rawToken, "Verification token cannot be null");

        if (recipient.isBlank()) {
            throw new IllegalArgumentException("Recipient cannot be blank");
        }

        if (rawToken.isBlank()) {
            throw new IllegalArgumentException("Verification token cannot be blank");
        }

        String verificationUrl = buildVerificationUrl(rawToken);

        String textBody = TEXT_INTRODUCTION
                + "\n\n"
                + verificationUrl
                + "\n\n"
                + "If you did not create this account, you can ignore this email.";

        String htmlBody = "<p>"
                + HTML_INTRODUCTION
                + "</p>"
                + "<p><a href=\""
                + verificationUrl
                + "\">Verify your email address</a></p>"
                + "<p>If you did not create this account, you can ignore this email.</p>";

        return new EmailMessage(
                recipient,
                SUBJECT,
                textBody,
                htmlBody
        );
    }

    private String buildVerificationUrl(String rawToken) {
        String configuredUrl = properties.getVerificationPageUrl();

        if (configuredUrl == null || configuredUrl.isBlank()) {
            throw new IllegalStateException(
                    "Email verification page URL is not configured"
            );
        }

        final URI baseUri;

        try {
            baseUri = URI.create(configuredUrl);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Email verification page URL is invalid",
                    exception
            );
        }

        if (!"https".equalsIgnoreCase(baseUri.getScheme())
                || baseUri.getHost() == null
                || baseUri.getHost().isBlank()
                || baseUri.getUserInfo() != null
                || !"/verify-email".equals(baseUri.getRawPath())
                || baseUri.getRawQuery() != null
                || baseUri.getRawFragment() != null) {
            throw new IllegalStateException(
                    "Email verification page URL must be an HTTPS "
                            + "URL ending in /verify-email without query or fragment"
            );
        }

        String encodedToken = URLEncoder.encode(
                rawToken,
                StandardCharsets.UTF_8
        ).replace("+", "%20");

        return baseUri.toASCIIString() + "#token=" + encodedToken;
    }
}
