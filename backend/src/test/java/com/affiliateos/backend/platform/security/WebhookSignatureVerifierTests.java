package com.affiliateos.backend.platform.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class WebhookSignatureVerifierTests {

    private static final String SECRET = "test-secret";
    private static final Duration WINDOW = Duration.ofMinutes(5);
    private static final Instant NOW = Instant.parse("2026-12-30T02:00:00Z");
    private static final byte[] BODY = "order_id=B1&status=pending".getBytes(StandardCharsets.UTF_8);

    @Test
    void acceptsValidSignatureAndOptionalPrefix() {
        String ts = Long.toString(NOW.getEpochSecond());
        String signature = WebhookSignatureVerifier.sign(SECRET, NOW, BODY);
        assertEquals(WebhookSignatureVerifier.Result.OK,
                WebhookSignatureVerifier.verify(SECRET, ts, signature, BODY, NOW, WINDOW));
        assertEquals(WebhookSignatureVerifier.Result.OK,
                WebhookSignatureVerifier.verify(SECRET, ts, "sha256=" + signature, BODY, NOW, WINDOW));
        assertEquals(WebhookSignatureVerifier.Result.OK,
                WebhookSignatureVerifier.verify(SECRET, ts, signature.toUpperCase(), BODY, NOW, WINDOW));
    }

    @Test
    void rejectsTamperedBodyAndWrongSecret() {
        String ts = Long.toString(NOW.getEpochSecond());
        String signature = WebhookSignatureVerifier.sign(SECRET, NOW, BODY);
        byte[] tampered = "order_id=B1&status=approved".getBytes(StandardCharsets.UTF_8);
        assertEquals(WebhookSignatureVerifier.Result.INVALID_SIGNATURE,
                WebhookSignatureVerifier.verify(SECRET, ts, signature, tampered, NOW, WINDOW));
        assertEquals(WebhookSignatureVerifier.Result.INVALID_SIGNATURE,
                WebhookSignatureVerifier.verify("other-secret", ts, signature, BODY, NOW, WINDOW));
        // signature bound to the timestamp: signing the body for another ts is not valid
        String otherTs = Long.toString(NOW.plusSeconds(10).getEpochSecond());
        assertEquals(WebhookSignatureVerifier.Result.INVALID_SIGNATURE,
                WebhookSignatureVerifier.verify(SECRET, otherTs, signature, BODY, NOW.plusSeconds(10), WINDOW));
    }

    @Test
    void rejectsStaleAndFarFutureTimestamps() {
        Instant stale = NOW.minusSeconds(301);
        String staleTs = Long.toString(stale.getEpochSecond());
        assertEquals(WebhookSignatureVerifier.Result.TIMESTAMP_OUT_OF_WINDOW,
                WebhookSignatureVerifier.verify(SECRET, staleTs,
                        WebhookSignatureVerifier.sign(SECRET, stale, BODY), BODY, NOW, WINDOW));
        Instant future = NOW.plusSeconds(301);
        String futureTs = Long.toString(future.getEpochSecond());
        assertEquals(WebhookSignatureVerifier.Result.TIMESTAMP_OUT_OF_WINDOW,
                WebhookSignatureVerifier.verify(SECRET, futureTs,
                        WebhookSignatureVerifier.sign(SECRET, future, BODY), BODY, NOW, WINDOW));
        // exactly at the window boundary is accepted
        Instant edge = NOW.minusSeconds(300);
        String edgeTs = Long.toString(edge.getEpochSecond());
        assertEquals(WebhookSignatureVerifier.Result.OK,
                WebhookSignatureVerifier.verify(SECRET, edgeTs,
                        WebhookSignatureVerifier.sign(SECRET, edge, BODY), BODY, NOW, WINDOW));
    }

    @Test
    void reportsMissingOrMalformedHeaders() {
        String ts = Long.toString(NOW.getEpochSecond());
        String signature = WebhookSignatureVerifier.sign(SECRET, NOW, BODY);
        assertEquals(WebhookSignatureVerifier.Result.MISSING_TIMESTAMP,
                WebhookSignatureVerifier.verify(SECRET, null, signature, BODY, NOW, WINDOW));
        assertEquals(WebhookSignatureVerifier.Result.INVALID_TIMESTAMP,
                WebhookSignatureVerifier.verify(SECRET, "not-a-number", signature, BODY, NOW, WINDOW));
        assertEquals(WebhookSignatureVerifier.Result.MISSING_SIGNATURE,
                WebhookSignatureVerifier.verify(SECRET, ts, null, BODY, NOW, WINDOW));
        assertEquals(WebhookSignatureVerifier.Result.INVALID_SIGNATURE,
                WebhookSignatureVerifier.verify(SECRET, ts, "zz", BODY, NOW, WINDOW));
        // empty secret never verifies
        assertEquals(WebhookSignatureVerifier.Result.INVALID_SIGNATURE,
                WebhookSignatureVerifier.verify("", ts, signature, BODY, NOW, WINDOW));
        assertFalse(WebhookSignatureVerifier.isSuccess(WebhookSignatureVerifier.Result.INVALID_SIGNATURE));
        assertTrue(WebhookSignatureVerifier.isSuccess(WebhookSignatureVerifier.Result.OK));
    }
}
