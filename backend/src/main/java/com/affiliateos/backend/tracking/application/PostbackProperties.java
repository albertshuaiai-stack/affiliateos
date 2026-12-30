package com.affiliateos.backend.tracking.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Postback ingress configuration (4.6 §7.1). HMAC is optional: when
 * hmac-secret is blank only the token is required; when configured, every
 * request must also carry X-AO-Signature + X-AO-Timestamp within the window.
 */
@Component
public class PostbackProperties {

    public static final int MAX_BODY_BYTES = 32 * 1024;

    private final String hmacSecret;
    private final int hmacWindowSeconds;
    private final int rateLimitPerMinute;

    public PostbackProperties(
            @Value("${affiliateos.tracking.postback.hmac-secret:}") String hmacSecret,
            @Value("${affiliateos.tracking.postback.hmac-window-seconds:300}") int hmacWindowSeconds,
            @Value("${affiliateos.tracking.postback.rate-limit-per-minute:120}") int rateLimitPerMinute
    ) {
        this.hmacSecret = hmacSecret == null ? "" : hmacSecret.trim();
        this.hmacWindowSeconds = hmacWindowSeconds;
        this.rateLimitPerMinute = rateLimitPerMinute;
    }

    public boolean hmacConfigured() {
        return !hmacSecret.isEmpty();
    }

    public String hmacSecret() {
        return hmacSecret;
    }

    public Duration hmacWindow() {
        return Duration.ofSeconds(hmacWindowSeconds);
    }

    public int rateLimitPerMinute() {
        return rateLimitPerMinute;
    }
}
