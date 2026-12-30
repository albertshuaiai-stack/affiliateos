package com.affiliateos.backend.tracking.application;

import java.security.SecureRandom;
import java.util.Base64;

/** Webhook token generation: 32 random bytes, URL-safe base64 without padding (shown once). */
public final class TrackingTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private TrackingTokens() {
    }

    public static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
