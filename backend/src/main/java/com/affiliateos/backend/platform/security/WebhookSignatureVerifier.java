package com.affiliateos.backend.platform.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Shared inbound webhook signature primitive (4.6 §15.11 A5; reusable by 4.11).
 * Signature = hex(HMAC-SHA256(secret, timestamp + "." + raw body)); the
 * timestamp is sent as epoch seconds in X-AO-Timestamp and must be within the
 * window of now (default +/- 5 minutes). Comparison is constant time. The
 * "sha256=" prefix on X-AO-Signature is accepted.
 */
public final class WebhookSignatureVerifier {

    public static final String SIGNATURE_HEADER = "X-AO-Signature";
    public static final String TIMESTAMP_HEADER = "X-AO-Timestamp";
    public static final Duration DEFAULT_WINDOW = Duration.ofMinutes(5);

    public enum Result {
        OK,
        MISSING_SIGNATURE,
        MISSING_TIMESTAMP,
        INVALID_TIMESTAMP,
        TIMESTAMP_OUT_OF_WINDOW,
        INVALID_SIGNATURE
    }

    private WebhookSignatureVerifier() {
    }

    public static boolean isSuccess(Result result) {
        return result == Result.OK;
    }

    public static Result verify(
            String secret,
            String timestampHeader,
            String signatureHeader,
            byte[] body,
            Instant now,
            Duration window
    ) {
        if (secret == null || secret.isBlank()) {
            return Result.INVALID_SIGNATURE;
        }
        if (timestampHeader == null || timestampHeader.isBlank()) {
            return Result.MISSING_TIMESTAMP;
        }
        long epochSeconds;
        try {
            epochSeconds = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException exception) {
            return Result.INVALID_TIMESTAMP;
        }
        Duration effectiveWindow = window == null ? DEFAULT_WINDOW : window;
        Instant timestamp = Instant.ofEpochSecond(epochSeconds);
        Instant reference = now == null ? Instant.now() : now;
        Duration skew = Duration.between(timestamp, reference).abs();
        if (skew.compareTo(effectiveWindow) > 0) {
            return Result.TIMESTAMP_OUT_OF_WINDOW;
        }
        if (signatureHeader == null || signatureHeader.isBlank()) {
            return Result.MISSING_SIGNATURE;
        }
        String provided = signatureHeader.trim();
        if (provided.regionMatches(true, 0, "sha256=", 0, 7)) {
            provided = provided.substring(7).trim();
        }
        byte[] providedBytes;
        try {
            providedBytes = HexFormat.of().parseHex(provided);
        } catch (IllegalArgumentException exception) {
            return Result.INVALID_SIGNATURE;
        }
        byte[] expectedBytes = signBytes(secret, timestampHeader.trim(), body == null ? new byte[0] : body);
        return MessageDigest.isEqual(expectedBytes, providedBytes) ? Result.OK : Result.INVALID_SIGNATURE;
    }

    public static String sign(String secret, Instant timestamp, byte[] body) {
        return HexFormat.of().formatHex(signBytes(secret, Long.toString(timestamp.getEpochSecond()),
                body == null ? new byte[0] : body));
    }

    private static byte[] signBytes(String secret, String timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update(timestamp.getBytes(StandardCharsets.US_ASCII));
            mac.update((byte) '.');
            mac.update(body);
            return mac.doFinal();
        } catch (Exception exception) {
            throw new IllegalStateException("HmacSHA256 is not available", exception);
        }
    }
}
