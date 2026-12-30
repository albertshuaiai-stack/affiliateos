package com.affiliateos.backend.integration.support;

import java.util.Set;

/**
 * Outbound resilience policy for one provider (Phase 1: basic timeouts,
 * in-process concurrency semaphore + approximate per-minute limit, simple
 * retries, SSRF allowlist/TLS/response size). Circuit breaker and Redis
 * distributed rate limiting are DEFERRED.
 */
public record IntegrationHttpPolicy(
        String providerCode,
        Set<String> allowedHosts,
        int maxAttempts,
        int baseBackoffSeconds,
        int maxBackoffSeconds,
        int connectTimeoutMs,
        int readTimeoutMs,
        int totalBudgetSeconds,
        int maxResponseBytes,
        int maxConcurrentRequests,
        Integer rateLimitPerMinute
) {

    public static final int DEFAULT_MAX_CONCURRENT_REQUESTS = 4;
    public static final int DEFAULT_MAX_RESPONSE_BYTES = 5 * 1024 * 1024;
    public static final int DEFAULT_TOTAL_BUDGET_SECONDS = 30;

    public IntegrationHttpPolicy {
        if (providerCode == null || providerCode.isBlank()) {
            throw new IllegalArgumentException("providerCode is required");
        }
        allowedHosts = allowedHosts == null ? Set.of() : Set.copyOf(allowedHosts);
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        if (maxConcurrentRequests < 1) {
            throw new IllegalArgumentException("maxConcurrentRequests must be >= 1");
        }
        if (maxResponseBytes < 1) {
            throw new IllegalArgumentException("maxResponseBytes must be >= 1");
        }
    }

    public static IntegrationHttpPolicy defaults(
            String providerCode,
            Set<String> allowedHosts
    ) {
        return new IntegrationHttpPolicy(
                providerCode,
                allowedHosts,
                3,
                1,
                60,
                5000,
                15000,
                DEFAULT_TOTAL_BUDGET_SECONDS,
                DEFAULT_MAX_RESPONSE_BYTES,
                DEFAULT_MAX_CONCURRENT_REQUESTS,
                null
        );
    }
}
