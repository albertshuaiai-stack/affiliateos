package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

@ConfigurationProperties(
        prefix = "affiliateos.identity.email-verification.resend-rate-limit"
)
public class EmailVerificationResendRateLimitProperties {

    private String hmacKey;

    private int emailMaxRequests = 3;

    private Duration emailWindow = Duration.ofHours(1);

    private int ipMaxRequests = 10;

    private Duration ipWindow = Duration.ofHours(1);

    public String getHmacKey() {
        return hmacKey;
    }

    public void setHmacKey(String hmacKey) {
        Objects.requireNonNull(hmacKey, "Rate limit HMAC key cannot be null");

        byte[] decoded;

        try {
            decoded = Base64.getDecoder().decode(hmacKey);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "Rate limit HMAC key must be valid Base64"
            );
        }

        try {
            if (decoded.length < 32) {
                throw new IllegalArgumentException(
                        "Rate limit HMAC key must contain at least 32 bytes"
                );
            }
        } finally {
            Arrays.fill(decoded, (byte) 0);
        }

        this.hmacKey = hmacKey;
    }

    public int getEmailMaxRequests() {
        return emailMaxRequests;
    }

    public void setEmailMaxRequests(int emailMaxRequests) {
        if (emailMaxRequests <= 0) {
            throw new IllegalArgumentException(
                    "Email resend rate limit must be positive"
            );
        }
        this.emailMaxRequests = emailMaxRequests;
    }

    public Duration getEmailWindow() {
        return emailWindow;
    }

    public void setEmailWindow(Duration emailWindow) {
        requirePositiveDuration(emailWindow, "Email rate limit window");
        this.emailWindow = emailWindow;
    }

    public int getIpMaxRequests() {
        return ipMaxRequests;
    }

    public void setIpMaxRequests(int ipMaxRequests) {
        if (ipMaxRequests <= 0) {
            throw new IllegalArgumentException(
                    "IP resend rate limit must be positive"
            );
        }
        this.ipMaxRequests = ipMaxRequests;
    }

    public Duration getIpWindow() {
        return ipWindow;
    }

    public void setIpWindow(Duration ipWindow) {
        requirePositiveDuration(ipWindow, "IP rate limit window");
        this.ipWindow = ipWindow;
    }

    private static void requirePositiveDuration(
            Duration duration,
            String description
    ) {
        Objects.requireNonNull(
                duration,
                description + " cannot be null"
        );

        if (duration.isZero()
                || duration.isNegative()
                || duration.toMillis() <= 0) {
            throw new IllegalArgumentException(
                    description + " must be positive"
            );
        }
    }
}
