package com.affiliateos.backend.identity.application;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class EmailVerificationResendRateLimiter {

    private static final String EMAIL_KEY_PREFIX =
            "affiliateos:identity:email-verification:resend:email:";

    private static final String IP_KEY_PREFIX =
            "affiliateos:identity:email-verification:resend:ip:";

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final StringRedisTemplate redisTemplate;

    private final RedisScript<Long> incrementScript;

    private final SecretKeySpec hmacKey;

    private final int emailMaxRequests;

    private final long emailWindowSeconds;

    private final int ipMaxRequests;

    private final long ipWindowSeconds;

    public EmailVerificationResendRateLimiter(
            StringRedisTemplate redisTemplate,
            RedisScript<Long> incrementScript,
            EmailVerificationResendRateLimitProperties properties
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate);
        this.incrementScript = Objects.requireNonNull(incrementScript);
        Objects.requireNonNull(
                properties,
                "Rate limit properties cannot be null"
        );

        String configuredHmacKey = properties.getHmacKey();

        if (configuredHmacKey == null || configuredHmacKey.isBlank()) {
            throw new IllegalStateException(
                    "Email verification resend rate limit HMAC key is required"
            );
        }

        byte[] decodedKey;

        try {
            decodedKey = java.util.Base64.getDecoder().decode(configuredHmacKey);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Email verification resend rate limit HMAC key must be valid Base64",
                    exception
            );
        }

        try {
            this.hmacKey = new SecretKeySpec(decodedKey, HMAC_ALGORITHM);
        } finally {
            java.util.Arrays.fill(decodedKey, (byte) 0);
        }

        this.emailMaxRequests = properties.getEmailMaxRequests();
        this.emailWindowSeconds = toWindowSeconds(properties.getEmailWindow());
        this.ipMaxRequests = properties.getIpMaxRequests();
        this.ipWindowSeconds = toWindowSeconds(properties.getIpWindow());
    }

    public boolean tryConsumeEmail(String email) {
        Objects.requireNonNull(email, "Email cannot be null");

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);

        if (normalizedEmail.isBlank()) {
            throw new IllegalArgumentException("Email cannot be blank");
        }

        return tryConsume(
                EMAIL_KEY_PREFIX + hmac("email:" + normalizedEmail),
                emailMaxRequests,
                emailWindowSeconds
        );
    }

    public boolean tryConsumeIp(String ipAddress) {
        Objects.requireNonNull(ipAddress, "IP address cannot be null");

        String normalizedIp = ipAddress.trim();

        if (normalizedIp.isBlank()) {
            throw new IllegalArgumentException("IP address cannot be blank");
        }

        return tryConsume(
                IP_KEY_PREFIX + hmac("ip:" + normalizedIp),
                ipMaxRequests,
                ipWindowSeconds
        );
    }

    private boolean tryConsume(
            String redisKey,
            int maximumRequests,
            long windowSeconds
    ) {
        Long result = redisTemplate.execute(
                incrementScript,
                List.of(redisKey),
                Integer.toString(maximumRequests),
                Long.toString(windowSeconds)
        );

        if (result == null) {
            throw new IllegalStateException(
                    "Redis rate limit script returned no result"
            );
        }

        return result == 1L;
    }

    private String hmac(String value) {
        byte[] input = value.getBytes(StandardCharsets.UTF_8);

        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(hmacKey);

            byte[] digest = mac.doFinal(input);

            try {
                return HexFormat.of().formatHex(digest);
            } finally {
                java.util.Arrays.fill(digest, (byte) 0);
            }
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(
                    "Unable to derive rate limit key",
                    exception
            );
        } finally {
            java.util.Arrays.fill(input, (byte) 0);
        }
    }

    private static long toWindowSeconds(java.time.Duration duration) {
        long seconds = duration.getSeconds();

        if (duration.getNano() > 0) {
            seconds = Math.addExact(seconds, 1);
        }

        if (seconds <= 0 || seconds > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Rate limit window must be between 1 and "
                            + Integer.MAX_VALUE + " seconds"
            );
        }

        return seconds;
    }
}
