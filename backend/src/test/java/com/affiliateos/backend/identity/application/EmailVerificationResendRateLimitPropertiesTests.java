package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailVerificationResendRateLimitPropertiesTests {

    @Test
    void defaultsShouldProvideConservativeRateLimits() {
        EmailVerificationResendRateLimitProperties properties =
                new EmailVerificationResendRateLimitProperties();

        assertEquals(3, properties.getEmailMaxRequests());
        assertEquals(Duration.ofHours(1), properties.getEmailWindow());
        assertEquals(10, properties.getIpMaxRequests());
        assertEquals(Duration.ofHours(1), properties.getIpWindow());
    }

    @Test
    void shouldAcceptBase64HmacKeyContainingAtLeast32Bytes() {
        EmailVerificationResendRateLimitProperties properties =
                new EmailVerificationResendRateLimitProperties();

        String key = Base64.getEncoder().encodeToString(new byte[32]);

        properties.setHmacKey(key);

        assertEquals(key, properties.getHmacKey());
    }

    @Test
    void shouldRejectInvalidBase64HmacKey() {
        EmailVerificationResendRateLimitProperties properties =
                new EmailVerificationResendRateLimitProperties();

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> properties.setHmacKey("not-valid-base64!")
        );

        assertTrue(exception.getMessage().contains("valid Base64"));
    }

    @Test
    void shouldRejectHmacKeyShorterThan32Bytes() {
        EmailVerificationResendRateLimitProperties properties =
                new EmailVerificationResendRateLimitProperties();

        String shortKey = Base64.getEncoder().encodeToString(
                "short-key".getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setHmacKey(shortKey)
        );
    }

    @Test
    void shouldRejectNonPositiveLimitsAndWindows() {
        EmailVerificationResendRateLimitProperties properties =
                new EmailVerificationResendRateLimitProperties();

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setEmailMaxRequests(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setIpMaxRequests(-1)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setEmailWindow(Duration.ZERO)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> properties.setIpWindow(Duration.ofMillis(-1))
        );
    }
}
