package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EmailVerificationResendRateLimitProperties.class)
public class EmailVerificationResendRateLimitConfiguration {

    private static final String INCREMENT_SCRIPT = """
            local current = redis.call('GET', KEYS[1])

            if current and tonumber(current) >= tonumber(ARGV[1]) then
                return 0
            end

            local count = redis.call('INCR', KEYS[1])

            if count == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[2])
            end

            return 1
            """;

    @Bean
    public RedisScript<Long> emailVerificationResendIncrementScript() {
        return new DefaultRedisScript<>(INCREMENT_SCRIPT, Long.class);
    }

    @Bean
    public EmailVerificationResendRateLimiter emailVerificationResendRateLimiter(
            StringRedisTemplate redisTemplate,
            RedisScript<Long> emailVerificationResendIncrementScript,
            EmailVerificationResendRateLimitProperties properties
    ) {
        return new EmailVerificationResendRateLimiter(
                redisTemplate,
                emailVerificationResendIncrementScript,
                properties
        );
    }
}
