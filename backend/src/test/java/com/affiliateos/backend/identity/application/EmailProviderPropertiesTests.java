package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class EmailProviderPropertiesTests {

    @Test
    void defaultsShouldProvideSafeMockAndResendConfiguration() {
        EmailProviderProperties properties =
                new EmailProviderProperties();

        EmailProviderProperties.Resend resend = properties.getResend();

        assertEquals(
                EmailProviderProperties.Type.MOCK,
                properties.getType()
        );
        assertFalse(resend.isEnabled());
        assertEquals("", resend.getApiKey());
        assertEquals("", resend.getFrom());
        assertEquals(Duration.ofSeconds(3), resend.getConnectTimeout());
        assertEquals(Duration.ofSeconds(10), resend.getRequestTimeout());
    }

    @Test
    void shouldAcceptValidResendConfiguration() {
        EmailProviderProperties properties =
                new EmailProviderProperties();

        EmailProviderProperties.Resend resend = properties.getResend();

        resend.setEnabled(true);
        resend.setApiKey("re_test_api_key");
        resend.setFrom("AffiliateOS <noreply@example.com>");
        resend.setConnectTimeout(Duration.ofSeconds(5));
        resend.setRequestTimeout(Duration.ofSeconds(15));

        assertTrue(resend.isEnabled());
        assertEquals("re_test_api_key", resend.getApiKey());
        assertEquals(
                "AffiliateOS <noreply@example.com>",
                resend.getFrom()
        );
        assertEquals(Duration.ofSeconds(5), resend.getConnectTimeout());
        assertEquals(Duration.ofSeconds(15), resend.getRequestTimeout());
    }

    @Test
    void shouldRejectNullApiKey() {
        EmailProviderProperties.Resend resend =
                new EmailProviderProperties.Resend();

        assertThrows(
                NullPointerException.class,
                () -> resend.setApiKey(null)
        );
    }

    @Test
    void shouldRejectNullSenderAddress() {
        EmailProviderProperties.Resend resend =
                new EmailProviderProperties.Resend();

        assertThrows(
                NullPointerException.class,
                () -> resend.setFrom(null)
        );
    }

    @Test
    void shouldRejectNonPositiveConnectTimeout() {
        EmailProviderProperties.Resend resend =
                new EmailProviderProperties.Resend();

        assertThrows(
                IllegalArgumentException.class,
                () -> resend.setConnectTimeout(Duration.ZERO)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> resend.setConnectTimeout(Duration.ofSeconds(-1))
        );
    }

    @Test
    void shouldRejectNonPositiveRequestTimeout() {
        EmailProviderProperties.Resend resend =
                new EmailProviderProperties.Resend();

        assertThrows(
                IllegalArgumentException.class,
                () -> resend.setRequestTimeout(Duration.ZERO)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> resend.setRequestTimeout(Duration.ofSeconds(-1))
        );
    }

    @Test
    void shouldRejectNullTimeouts() {
        EmailProviderProperties.Resend resend =
                new EmailProviderProperties.Resend();

        assertThrows(
                NullPointerException.class,
                () -> resend.setConnectTimeout(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> resend.setRequestTimeout(null)
        );
    }

    @Test
    void timeoutSettersShouldNotDependOnPropertyBindingOrder() {
        EmailProviderProperties.Resend resend =
                new EmailProviderProperties.Resend();

        resend.setConnectTimeout(Duration.ofSeconds(20));
        resend.setRequestTimeout(Duration.ofSeconds(30));

        assertEquals(
                Duration.ofSeconds(20),
                resend.getConnectTimeout()
        );
        assertEquals(
                Duration.ofSeconds(30),
                resend.getRequestTimeout()
        );
    }
}
