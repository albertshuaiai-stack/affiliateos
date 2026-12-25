package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EmailDeliveryResultTests {

    @Test
    void shouldCreateSuccessfulResultWithoutFailureCode() {
        EmailDeliveryResult result = EmailDeliveryResult.success();

        assertEquals(EmailDeliveryResult.Status.SUCCESS, result.status());
        assertNull(result.failureCode());
    }

    @Test
    void shouldCreateTransientFailureWithControlledCode() {
        EmailDeliveryResult result =
                EmailDeliveryResult.transientFailure("PROVIDER_TIMEOUT");

        assertEquals(
                EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                result.status()
        );
        assertEquals("PROVIDER_TIMEOUT", result.failureCode());
    }

    @Test
    void shouldCreatePermanentFailureWithControlledCode() {
        EmailDeliveryResult result =
                EmailDeliveryResult.permanentFailure("INVALID_RECIPIENT");

        assertEquals(
                EmailDeliveryResult.Status.PERMANENT_FAILURE,
                result.status()
        );
        assertEquals("INVALID_RECIPIENT", result.failureCode());
    }

    @Test
    void shouldRejectNullStatus() {
        assertThrows(
                NullPointerException.class,
                () -> new EmailDeliveryResult(null, null)
        );
    }

    @Test
    void shouldRejectFailureCodeOnSuccess() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EmailDeliveryResult(
                        EmailDeliveryResult.Status.SUCCESS,
                        "UNEXPECTED_ERROR"
                )
        );
    }

    @Test
    void shouldRejectMissingFailureCode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EmailDeliveryResult(
                        EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                        null
                )
        );
    }

    @Test
    void shouldRejectBlankFailureCode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> EmailDeliveryResult.transientFailure(" ")
        );
    }

    @Test
    void shouldRejectLowercaseFailureCode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> EmailDeliveryResult.permanentFailure("invalid_recipient")
        );
    }

    @Test
    void shouldRejectFailureCodeContainingSpaces() {
        assertThrows(
                IllegalArgumentException.class,
                () -> EmailDeliveryResult.transientFailure("PROVIDER TIMEOUT")
        );
    }

    @Test
    void shouldRejectFailureCodeLongerThanOneHundredCharacters() {
        String failureCode = "A" + "B".repeat(100);

        assertThrows(
                IllegalArgumentException.class,
                () -> EmailDeliveryResult.transientFailure(failureCode)
        );
    }
}
