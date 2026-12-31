package com.affiliateos.backend.ai.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side verification of the Python -> Java HMAC contract (4.8 §7.1):
 * X-AO-Service-Id / X-AO-Timestamp / X-AO-Nonce / X-AO-Signature where
 * signature = hex(hmac_sha256(secret, service|ts|nonce|METHOD|path|sha256(body)))
 * and sha256(body) is the lowercase hex digest.
 *
 * Replay protection: timestamp must be within the configured window (+/-300s)
 * and a nonce is single-use for the configured TTL (10 minutes). The nonce
 * cache is in-memory per JVM instance (fail-closed); a multi-instance
 * deployment needs a shared cache (see 4.8.4 handoff note).
 * Canonical/signing helpers are shared with the outbound client so both
 * directions use the exact same canonical form.
 */
public class AiInternalAuthService {

    private static final int MAX_NONCE_ENTRIES = 2048;

    private final AiInternalProperties properties;
    private final Clock clock;
    private final ConcurrentHashMap<String, Instant> usedNonces = new ConcurrentHashMap<>();

    public AiInternalAuthService(AiInternalProperties properties, Clock clock) {
        if (properties.isEnabled()
                && (properties.getHmacSecret() == null || properties.getHmacSecret().length() < 16)) {
            throw new IllegalStateException(
                    "affiliateos.ai.internal.hmac-secret (>= 16 chars) is required when the internal API is enabled");
        }
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Verifies the header values against the request and consumes the nonce.
     * Returns the verified service id.
     *
     * @throws InternalAuthException on any authentication/replay failure
     */
    public String verify(
            String serviceId,
            String timestamp,
            String nonce,
            String signature,
            String method,
            String path,
            byte[] body
    ) {
        if (serviceId == null || serviceId.isBlank() || timestamp == null || timestamp.isBlank()
                || nonce == null || nonce.isBlank() || signature == null || signature.isBlank()) {
            throw new InternalAuthException();
        }
        if (!properties.isEnabled() || properties.getHmacSecret() == null
                || properties.getHmacSecret().length() < 16) {
            throw new InternalAuthException();
        }
        if (properties.getAllowedServiceIds() == null
                || !properties.getAllowedServiceIds().contains(serviceId.trim())) {
            throw new InternalAuthException();
        }
        String timestampRaw = timestamp.trim();
        long timestampSeconds;
        try {
            timestampSeconds = Long.parseLong(timestampRaw);
        } catch (NumberFormatException exception) {
            throw new InternalAuthException();
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        long windowSeconds = Math.max(1L, properties.getTimestampWindow().toSeconds());
        if (Math.abs(now.getEpochSecond() - timestampSeconds) > windowSeconds) {
            throw new InternalAuthException();
        }
        String nonceValue = nonce.trim();
        if (nonceValue.length() < 16 || nonceValue.length() > 128
                || !nonceValue.matches("^[A-Za-z0-9._~-]+$")) {
            throw new InternalAuthException();
        }
        String signatureValue = signature.trim();
        if (signatureValue.length() != 64 || !signatureValue.matches("^[0-9a-fA-F]{64}$")) {
            throw new InternalAuthException();
        }
        String expected = HttpAgentRuntimeClient.sign(
                properties.getHmacSecret(), serviceId.trim(), timestampRaw, nonceValue, method, path, body);
        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.US_ASCII),
                signatureValue.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII))) {
            throw new InternalAuthException();
        }
        // Only after the signature is proven valid: consume the nonce exactly once.
        consumeNonce(serviceId.trim() + ":" + nonceValue, now);
        return serviceId.trim();
    }

    private void consumeNonce(String key, Instant now) {
        if (usedNonces.size() >= MAX_NONCE_ENTRIES) {
            usedNonces.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
            if (usedNonces.size() >= MAX_NONCE_ENTRIES) {
                // Fail closed instead of evicting live nonces (evicting would reopen a replay window).
                throw new InternalAuthException();
            }
        }
        Duration ttl = properties.getNonceTtl();
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new InternalAuthException();
        }
        Instant expiresAt = now.plus(ttl);
        Instant[] seen = new Instant[1];
        usedNonces.compute(key, (ignored, previous) -> {
            if (previous != null && previous.isAfter(now)) {
                seen[0] = previous;
                return previous;
            }
            return expiresAt;
        });
        if (seen[0] != null) {
            throw new InternalAuthException();
        }
    }
}
