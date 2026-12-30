package com.affiliateos.backend.integration.application;

/**
 * Result of {@code testConnection}. Error codes are internal enums
 * (AUTH_FAILED / TIMEOUT / RATE_LIMITED / UPSTREAM_5XX / INVALID_CONFIG ...);
 * the provider's raw response body is never exposed.
 */
public record ConnectionTestResult(
        boolean ok,
        String errorCode,
        Long latencyMs
) {

    public static ConnectionTestResult success(long latencyMs) {
        return new ConnectionTestResult(true, null, latencyMs);
    }

    public static ConnectionTestResult failure(String errorCode) {
        return new ConnectionTestResult(false, errorCode, null);
    }
}
