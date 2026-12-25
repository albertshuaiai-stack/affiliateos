package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EmailProviderTests {

    @Test
    void shouldPassComposedMessageToProviderImplementation() {
        EmailMessage expectedMessage = new EmailMessage(
                "recipient@example.com",
                "Subject",
                "Body",
                null
        );

        EmailProvider provider = message -> {
            assertSame(expectedMessage, message);
            return EmailDeliveryResult.success();
        };

        EmailDeliveryResult result = provider.send(expectedMessage);

        assertEquals(EmailDeliveryResult.Status.SUCCESS, result.status());
        assertNull(result.failureCode());
    }

    @Test
    void shouldReturnTransientFailureFromProviderImplementation() {
        EmailProvider provider =
                message -> EmailDeliveryResult.transientFailure("PROVIDER_TIMEOUT");

        EmailDeliveryResult result = provider.send(
                new EmailMessage(
                        "recipient@example.com",
                        "Subject",
                        "Body",
                        null
                )
        );

        assertEquals(
                EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                result.status()
        );
        assertEquals("PROVIDER_TIMEOUT", result.failureCode());
    }

    @Test
    void shouldReturnPermanentFailureFromProviderImplementation() {
        EmailProvider provider =
                message -> EmailDeliveryResult.permanentFailure("INVALID_RECIPIENT");

        EmailDeliveryResult result = provider.send(
                new EmailMessage(
                        "recipient@example.com",
                        "Subject",
                        "Body",
                        null
                )
        );

        assertEquals(
                EmailDeliveryResult.Status.PERMANENT_FAILURE,
                result.status()
        );
        assertEquals("INVALID_RECIPIENT", result.failureCode());
    }
}
