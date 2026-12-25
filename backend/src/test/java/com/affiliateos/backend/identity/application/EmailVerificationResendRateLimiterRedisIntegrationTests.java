package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class EmailVerificationResendRateLimiterRedisIntegrationTests {

    private static final String TEST_PASSWORD =
            "affiliateos-redis-test-password";

    private static final String TEST_HMAC_KEY =
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private static final String EMAIL_KEY_PREFIX =
            "affiliateos:identity:email-verification:resend:email:";

    private static final String IP_KEY_PREFIX =
            "affiliateos:identity:email-verification:resend:ip:";

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(
                    DockerImageName.parse("redis:7.4-alpine")
            )
                    .withExposedPorts(6379)
                    .withCommand(
                            "redis-server",
                            "--requirepass",
                            TEST_PASSWORD
                    );

    private LettuceConnectionFactory connectionFactory;

    private StringRedisTemplate redisTemplate;

    private RedisScript<Long> incrementScript;

    @BeforeEach
    void setUp() {
        connectionFactory = new LettuceConnectionFactory(
                REDIS.getHost(),
                REDIS.getMappedPort(6379)
        );

        connectionFactory.setPassword(TEST_PASSWORD);

        connectionFactory.afterPropertiesSet();

        redisTemplate = new StringRedisTemplate();
        redisTemplate.setConnectionFactory(connectionFactory);
        redisTemplate.afterPropertiesSet();

        incrementScript =
                new EmailVerificationResendRateLimitConfiguration()
                        .emailVerificationResendIncrementScript();

        Set<String> existingKeys = redisTemplate.keys("*");

        if (existingKeys != null && !existingKeys.isEmpty()) {
            redisTemplate.delete(existingKeys);
        }
    }

    @AfterEach
    void tearDown() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void shouldEnforceEmailQuotaAndStoreOnlyHmacDerivedKey()
            throws Exception {

        EmailVerificationResendRateLimiter limiter =
                createLimiter(3, Duration.ofHours(1), 10, Duration.ofHours(1));

        String email = "RateLimitTest@example.com";

        assertTrue(limiter.tryConsumeEmail(email));
        assertTrue(limiter.tryConsumeEmail(email));
        assertTrue(limiter.tryConsumeEmail(email));
        assertFalse(limiter.tryConsumeEmail(email));

        Set<String> keys = redisTemplate.keys(EMAIL_KEY_PREFIX + "*");

        assertNotNull(keys);
        assertEquals(1, keys.size());

        String storedKey = keys.iterator().next();

        assertFalse(
                storedKey.contains("RateLimitTest"),
                "Redis key must not contain the raw email"
        );

        assertFalse(
                storedKey.contains("ratelimittest@example.com"),
                "Redis key must not contain the normalized raw email"
        );

        Long ttl = redisTemplate.getExpire(
                storedKey,
                TimeUnit.SECONDS
        );

        assertNotNull(ttl);
        assertTrue(ttl > 0, "Rate limit key must have an expiration");
    }

    @Test
    void shouldEnforceEmailQuotaAtomicallyUnderConcurrency()
            throws Exception {

        int requestCount = 40;
        int allowedRequests = 3;

        EmailVerificationResendRateLimiter limiter =
                createLimiter(
                        allowedRequests,
                        Duration.ofHours(1),
                        100,
                        Duration.ofHours(1)
                );

        ExecutorService executor =
                Executors.newFixedThreadPool(requestCount);

        CountDownLatch ready = new CountDownLatch(requestCount);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<Future<Boolean>> futures = new ArrayList<>();

            for (int i = 0; i < requestCount; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();

                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException(
                                "Concurrent test start timed out"
                        );
                    }

                    return limiter.tryConsumeEmail(
                            "concurrent@example.com"
                    );
                }));
            }

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "All workers must be ready before starting"
            );

            start.countDown();

            int successfulRequests = 0;

            for (Future<Boolean> future : futures) {
                if (future.get(15, TimeUnit.SECONDS)) {
                    successfulRequests++;
                }
            }

            assertEquals(
                    allowedRequests,
                    successfulRequests,
                    "Atomic Redis quota must allow exactly the configured limit"
            );
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void shouldEnforceIpQuotaIndependently()
            throws Exception {

        EmailVerificationResendRateLimiter limiter =
                createLimiter(
                        3,
                        Duration.ofHours(1),
                        2,
                        Duration.ofHours(1)
                );

        assertTrue(limiter.tryConsumeEmail("ip-test@example.com"));

        assertTrue(limiter.tryConsumeIp("198.51.100.10"));
        assertTrue(limiter.tryConsumeIp("198.51.100.10"));
        assertFalse(limiter.tryConsumeIp("198.51.100.10"));

        Set<String> emailKeys = redisTemplate.keys(
                EMAIL_KEY_PREFIX + "*"
        );

        Set<String> ipKeys = redisTemplate.keys(
                IP_KEY_PREFIX + "*"
        );

        assertNotNull(emailKeys);
        assertNotNull(ipKeys);

        assertEquals(1, emailKeys.size());
        assertEquals(1, ipKeys.size());
    }

    @Test
    void shouldAllowEmailRequestAgainAfterWindowExpires()
            throws Exception {

        EmailVerificationResendRateLimiter limiter =
                createLimiter(
                        1,
                        Duration.ofSeconds(1),
                        10,
                        Duration.ofHours(1)
                );

        String email = "expiration@example.com";

        assertTrue(limiter.tryConsumeEmail(email));
        assertFalse(limiter.tryConsumeEmail(email));

        Thread.sleep(1_200);

        assertTrue(
                limiter.tryConsumeEmail(email),
                "A new request should be allowed after the fixed window expires"
        );
    }

    @Test
    void shouldFailClosedWhenRedisRejectsAuthentication() {

        LettuceConnectionFactory failingConnectionFactory =
                new LettuceConnectionFactory(
                        REDIS.getHost(),
                        REDIS.getMappedPort(6379)
                );

        failingConnectionFactory.setPassword(
                "intentionally-incorrect-test-password"
        );

        failingConnectionFactory.afterPropertiesSet();

        try {
            StringRedisTemplate failingRedisTemplate =
                    new StringRedisTemplate();

            failingRedisTemplate.setConnectionFactory(
                    failingConnectionFactory
            );

            failingRedisTemplate.afterPropertiesSet();

            EmailVerificationResendRateLimitProperties properties =
                    new EmailVerificationResendRateLimitProperties();

            properties.setHmacKey(TEST_HMAC_KEY);

            EmailVerificationResendRateLimiter failingLimiter =
                    new EmailVerificationResendRateLimiter(
                            failingRedisTemplate,
                            incrementScript,
                            properties
                    );

            assertThrows(
                    RuntimeException.class,
                    () -> failingLimiter.tryConsumeEmail(
                            "redis-failure@example.com"
                    ),
                    "Redis authentication failure must never allow a request"
            );
        } finally {
            failingConnectionFactory.destroy();
        }
    }

    private EmailVerificationResendRateLimiter createLimiter(
            int emailMaxRequests,
            Duration emailWindow,
            int ipMaxRequests,
            Duration ipWindow
    ) {
        EmailVerificationResendRateLimitProperties properties =
                new EmailVerificationResendRateLimitProperties();

        properties.setHmacKey(TEST_HMAC_KEY);
        properties.setEmailMaxRequests(emailMaxRequests);
        properties.setEmailWindow(emailWindow);
        properties.setIpMaxRequests(ipMaxRequests);
        properties.setIpWindow(ipWindow);

        return new EmailVerificationResendRateLimiter(
                redisTemplate,
                incrementScript,
                properties
        );
    }
}
