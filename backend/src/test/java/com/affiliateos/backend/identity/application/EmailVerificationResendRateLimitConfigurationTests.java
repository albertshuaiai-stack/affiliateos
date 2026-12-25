package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EmailVerificationResendRateLimitConfigurationTests {

    private static final String VALID_KEY =
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            EmailVerificationResendRateLimitConfiguration.class
                    )
                    .withBean(
                            StringRedisTemplate.class,
                            () -> mock(StringRedisTemplate.class)
                    );

    @Test
    void shouldCreateRateLimiterWithValidConfiguration() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-verification.resend-rate-limit.hmac-key="
                                + VALID_KEY
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context)
                            .hasSingleBean(EmailVerificationResendRateLimiter.class);
                    assertThat(context)
                            .hasSingleBean(EmailVerificationResendRateLimitProperties.class);
                    assertThat(context)
                            .hasSingleBean(RedisScript.class);
                });
    }

    @Test
    void shouldFailWhenHmacKeyIsMissing() {
        contextRunner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailWhenHmacKeyIsBlank() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-verification.resend-rate-limit.hmac-key="
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailWhenHmacKeyIsTooShort() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-verification.resend-rate-limit.hmac-key=AQIDBA=="
                )
                .run(context -> assertThat(context).hasFailed());
    }
}
