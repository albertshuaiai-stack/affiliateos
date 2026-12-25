package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;


import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EmailVerificationPayloadDecoderTests {

    private static final UUID USER_ID =
            UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private static final String TOKEN = "test-verification-token";

    private EmailVerificationPayloadDecoder decoder;

    @BeforeEach
    void setUp() {
        decoder = new EmailVerificationPayloadDecoder();
    }

    @Test
    void decodesValidSchemaVersionOnePayload() {
        var decoded = decoder.decode(
                payload(validJson()),
                USER_ID
        );

        assertEquals(USER_ID, decoded.userId());
        assertEquals(TOKEN, decoded.verificationToken());
    }

    @Test
    void rejectsEmptyPayload() {
        assertInvalid(new byte[0], USER_ID);
    }

    @Test
    void rejectsMalformedJson() {
        assertInvalid(payload("{invalid-json"), USER_ID);
    }

    @Test
    void rejectsNonObjectJson() {
        assertInvalid(payload("[]"), USER_ID);
    }

    @Test
    void rejectsMissingFields() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 1,
                          "userId": "%s"
                        }
                        """.formatted(USER_ID)),
                USER_ID
        );
    }

    @Test
    void rejectsUnknownFields() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 1,
                          "userId": "%s",
                          "verificationToken": "%s",
                          "unexpected": true
                        }
                        """.formatted(USER_ID, TOKEN)),
                USER_ID
        );
    }

    @Test
    void rejectsStringSchemaVersion() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": "1",
                          "userId": "%s",
                          "verificationToken": "%s"
                        }
                        """.formatted(USER_ID, TOKEN)),
                USER_ID
        );
    }

    @Test
    void rejectsFractionalSchemaVersion() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 1.0,
                          "userId": "%s",
                          "verificationToken": "%s"
                        }
                        """.formatted(USER_ID, TOKEN)),
                USER_ID
        );
    }

    @Test
    void rejectsUnsupportedSchemaVersion() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 2,
                          "userId": "%s",
                          "verificationToken": "%s"
                        }
                        """.formatted(USER_ID, TOKEN)),
                USER_ID
        );
    }

    @Test
    void rejectsInvalidUserId() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 1,
                          "userId": "not-a-uuid",
                          "verificationToken": "%s"
                        }
                        """.formatted(TOKEN)),
                USER_ID
        );
    }

    @Test
    void rejectsPayloadUserIdThatDoesNotMatchAggregateId() {
        UUID anotherUserId = UUID.randomUUID();

        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 1,
                          "userId": "%s",
                          "verificationToken": "%s"
                        }
                        """.formatted(anotherUserId, TOKEN)),
                USER_ID
        );
    }

    @Test
    void rejectsNonTextualVerificationToken() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 1,
                          "userId": "%s",
                          "verificationToken": 123
                        }
                        """.formatted(USER_ID)),
                USER_ID
        );
    }

    @Test
    void rejectsBlankVerificationToken() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 1,
                          "userId": "%s",
                          "verificationToken": "   "
                        }
                        """.formatted(USER_ID)),
                USER_ID
        );
    }

    @Test
    void rejectsDuplicateJsonFields() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 1,
                          "userId": "%s",
                          "verificationToken": "first-token",
                          "verificationToken": "second-token"
                        }
                        """.formatted(USER_ID)),
                USER_ID
        );
    }

    @Test
    void rejectsTrailingJsonValue() {
        assertInvalid(
                payload(validJson() + " {}"),
                USER_ID
        );
    }

    @Test
    void rejectsSchemaVersionOutsideIntegerRange() {
        assertInvalid(
                payload("""
                        {
                          "schemaVersion": 4294967297,
                          "userId": "%s",
                          "verificationToken": "%s"
                        }
                        """.formatted(USER_ID, TOKEN)),
                USER_ID
        );
    }

    @Test
    void rejectsNullExpectedAggregateId() {
        assertThrows(
                NullPointerException.class,
                () -> decoder.decode(payload(validJson()), null)
        );
    }

    @Test
    void rejectsNullPlaintext() {
        assertThrows(
                NullPointerException.class,
                () -> decoder.decode(null, USER_ID)
        );
    }

    private static String validJson() {
        return """
                {
                  "schemaVersion": 1,
                  "userId": "%s",
                  "verificationToken": "%s"
                }
                """.formatted(USER_ID, TOKEN);
    }

    private static byte[] payload(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private void assertInvalid(byte[] plaintext, UUID aggregateId) {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> decoder.decode(plaintext, aggregateId)
        );

        assertEquals(
                "Email verification outbox payload is invalid",
                exception.getMessage()
        );
    }
}
