package com.affiliateos.backend.integration.support;

/**
 * Transport seam for {@link IntegrationHttpClient}. The production transport
 * uses JDK {@link java.net.http.HttpClient}; tests inject a fake transport so
 * the suite performs zero real outbound calls.
 */
@FunctionalInterface
public interface HttpTransport {

    /**
     * Performs a single outbound attempt. Implementations must not follow
     * redirects and must bound the response body to {@code maxResponseBytes}.
     * Failures are signalled with {@link IntegrationHttpException} codes
     * {@code TIMEOUT}, {@code NETWORK} or {@code RESPONSE_TOO_LARGE}.
     */
    IntegrationHttpResponse send(
            IntegrationHttpRequest request,
            int connectTimeoutMs,
            int readTimeoutMs,
            int maxResponseBytes
    );
}
