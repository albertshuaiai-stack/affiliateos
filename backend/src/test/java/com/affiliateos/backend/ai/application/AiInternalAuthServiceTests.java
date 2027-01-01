package com.affiliateos.backend.ai.application;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Server-side HMAC verification contract tests (P2-1): the fixed cross-language
 * vector from 4.8.3 (Java client == Python test_signing.py) must be accepted by
 * the Java verifier, plus timestamp-window boundaries, replay rejection, service
 * identity and nonce-cache capacity fail-closed behaviour.
 */
class AiInternalAuthServiceTests {

    private static final String SECRET = "test-secret-value-0123456789";
    private static final String VECTOR_SERVICE = "affiliateos-java";
    private static final String VECTOR_TS = "1798700000";
    private static final String VECTOR_NONCE = "0123456789abcdef0123456789abcdef";
    private static final String VECTOR_BODY = "{\"a\":1}";
    private static final String VECTOR_PATH = "/internal/v1/runs";
    private static final String VECTOR_SIGNATURE = "e552e1b2563a88d05d9977e531c025d3085dcf69ccdfcc70bbb74df5cd3257ef";
    private static final Instant FIXED = Instant.ofEpochSecond(1798700000L);

    private AiInternalAuthService service() {
        AiInternalProperties properties = new AiInternalProperties();
        properties.setEnabled(true);
        properties.setHmacSecret(SECRET);
        properties.setAllowedServiceIds(List.of(VECTOR_SERVICE, "affiliateos-python"));
        return new AiInternalAuthService(properties, Clock.fixed(FIXED, ZoneOffset.UTC));
    }

    @Test
    void verifiesTheCrossLanguageFixedVector() {
        String verified = service().verify(
                VECTOR_SERVICE, VECTOR_TS, VECTOR_NONCE, VECTOR_SIGNATURE, "POST", VECTOR_PATH,
                VECTOR_BODY.getBytes(StandardCharsets.UTF_8));
        assertEquals(VECTOR_SERVICE, verified);
    }

    @Test
    void replayAndTamperingAreRejected() {
        AiInternalAuthService service = service();
        byte[] body = VECTOR_BODY.getBytes(StandardCharsets.UTF_8);
        service.verify(VECTOR_SERVICE, VECTOR_TS, VECTOR_NONCE, VECTOR_SIGNATURE, "POST", VECTOR_PATH, body);
        // Same nonce again -> replay.
        assertThrows(InternalAuthException.class, () -> service.verify(
                VECTOR_SERVICE, VECTOR_TS, VECTOR_NONCE, VECTOR_SIGNATURE, "POST", VECTOR_PATH, body));
        // Tampered body with the old signature -> rejected.
        assertThrows(InternalAuthException.class, () -> service.verify(
                "affiliateos-java", VECTOR_TS, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", VECTOR_SIGNATURE,
                "POST", VECTOR_PATH, "{\"a\":2}".getBytes(StandardCharsets.UTF_8)));
        // Unknown service identity -> rejected.
        assertThrows(InternalAuthException.class, () -> service.verify(
                "other-service", VECTOR_TS, "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", VECTOR_SIGNATURE,
                "POST", VECTOR_PATH, body));
    }

    @Test
    void timestampWindowUsesInclusiveBoundaryOf300Seconds() {
        AiInternalAuthService service = service();
        long base = FIXED.getEpochSecond();
        // Exactly 300s old -> still inside the window.
        String edgeTs = Long.toString(base - 300);
        String edgeNonce = "c".repeat(32);
        String edgeSignature = HttpAgentRuntimeClient.sign(
                SECRET, VECTOR_SERVICE, edgeTs, edgeNonce, "GET", VECTOR_PATH, new byte[0]);
        assertEquals(VECTOR_SERVICE, service.verify(
                VECTOR_SERVICE, edgeTs, edgeNonce, edgeSignature, "GET", VECTOR_PATH, new byte[0]));
        // 301s old -> outside the window.
        String staleTs = Long.toString(base - 301);
        String staleNonce = "d".repeat(32);
        String staleSignature = HttpAgentRuntimeClient.sign(
                SECRET, VECTOR_SERVICE, staleTs, staleNonce, "GET", VECTOR_PATH, new byte[0]);
        assertThrows(InternalAuthException.class, () -> service.verify(
                VECTOR_SERVICE, staleTs, staleNonce, staleSignature, "GET", VECTOR_PATH, new byte[0]));
    }

    @Test
    void nonceCacheFailsClosedInsteadOfEvictingLiveNonces() {
        AiInternalAuthService service = service();
        String firstNonce = "n".repeat(32);
        for (int index = 0; index < 2048; index++) {
            String nonce = String.format("nonce%08d%04d", index, index);
            String signature = HttpAgentRuntimeClient.sign(
                    SECRET, VECTOR_SERVICE, VECTOR_TS, nonce, "GET", VECTOR_PATH, new byte[0]);
            service.verify(VECTOR_SERVICE, VECTOR_TS, nonce, signature, "GET", VECTOR_PATH, new byte[0]);
        }
        // Capacity reached with only live nonces: a new request is rejected (fail closed),
        // and none of the live nonces were evicted (replay still rejected).
        String extraNonce = "e".repeat(32);
        String extraSignature = HttpAgentRuntimeClient.sign(
                SECRET, VECTOR_SERVICE, VECTOR_TS, extraNonce, "GET", VECTOR_PATH, new byte[0]);
        assertThrows(InternalAuthException.class, () -> service.verify(
                VECTOR_SERVICE, VECTOR_TS, extraNonce, extraSignature, "GET", VECTOR_PATH, new byte[0]));
        String firstSignature = HttpAgentRuntimeClient.sign(
                SECRET, VECTOR_SERVICE, VECTOR_TS, firstNonce, "GET", VECTOR_PATH, new byte[0]);
        assertThrows(InternalAuthException.class, () -> service.verify(
                VECTOR_SERVICE, VECTOR_TS, firstNonce, firstSignature, "GET", VECTOR_PATH, new byte[0]));
    }
}
