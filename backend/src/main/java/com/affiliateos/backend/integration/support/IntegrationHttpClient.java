package com.affiliateos.backend.integration.support;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Shared outbound HTTP client for integration adapters (4.11 design §6.5
 * Phase 1). Provides:
 *
 * <ul>
 *   <li>strict HTTPS with certificate/hostname validation (no redirects);</li>
 *   <li>SSRF protection: adapter-declared host allowlist, DNS resolution and
 *       private/loopback/link-local/metadata address rejection before every
 *       attempt, no credentials in the URL;</li>
 *   <li>bounded response size and per-request timeouts;</li>
 *   <li>in-process per-provider concurrency semaphore and approximate
 *       per-minute rate limit;</li>
 *   <li>simple exponential-backoff retries for idempotent requests only
 *       (respects Retry-After up to 120s; never retries 4xx except 429);</li>
 *   <li>error mapping to internal error codes (AUTH_FAILED, FORBIDDEN,
 *       RATE_LIMITED, UPSTREAM_5XX, TIMEOUT, NETWORK, INVALID_PAYLOAD).</li>
 * </ul>
 *
 * <p>DEFERRED (Phase 2+): circuit breaker, Redis distributed rate limiting.
 * The DNS check is repeated before every attempt; IP pinning of the TCP
 * connection is a Phase 2 hardening item (the JDK client re-resolves the host
 * after this pre-check).</p>
 */
public class IntegrationHttpClient {

    private static final int MAX_RETRY_AFTER_SECONDS = 120;
    private static final Set<String> RETRYABLE_CODES =
            Set.of("TIMEOUT", "NETWORK", "RATE_LIMITED", "UPSTREAM_5XX");
    private static final List<String> CREDENTIAL_QUERY_MARKERS = List.of(
            "access_token=", "token=", "api_key=", "apikey=", "key=",
            "secret=", "password=", "signature=", "sig="
    );

    private final HttpTransport transport;
    private final Clock clock;
    private final Sleeper sleeper;
    private final HostResolver hostResolver;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Semaphore> semaphores = new ConcurrentHashMap<>();
    private final Map<String, RateWindow> rateWindows = new ConcurrentHashMap<>();

    public IntegrationHttpClient(
            HttpTransport transport,
            Clock clock,
            Sleeper sleeper,
            HostResolver hostResolver
    ) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
        this.hostResolver = Objects.requireNonNull(hostResolver, "hostResolver");
    }

    public IntegrationHttpResponse execute(
            IntegrationHttpRequest request,
            IntegrationHttpPolicy policy
    ) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(policy, "policy");

        validateDestination(request, policy);

        Semaphore semaphore = semaphores.computeIfAbsent(
                policy.providerCode(),
                key -> new Semaphore(policy.maxConcurrentRequests(), true)
        );
        if (!semaphore.tryAcquire()) {
            throw new IntegrationHttpException(
                    "RATE_LIMITED",
                    "Local concurrency limit reached for provider"
            );
        }
        try {
            checkAndConsumeRateLimit(policy);
            return executeWithRetry(request, policy);
        } finally {
            semaphore.release();
        }
    }

    private void checkAndConsumeRateLimit(IntegrationHttpPolicy policy) {
        Integer limit = policy.rateLimitPerMinute();
        if (limit == null || limit <= 0) {
            return;
        }
        RateWindow window = rateWindows.computeIfAbsent(
                policy.providerCode(),
                key -> new RateWindow(clock.millis())
        );
        synchronized (window) {
            long now = clock.millis();
            if (now - window.windowStartMillis >= 60_000L) {
                window.windowStartMillis = now;
                window.count = 0;
            }
            if (window.count >= limit) {
                throw new IntegrationHttpException(
                        "RATE_LIMITED",
                        "Local per-minute rate limit reached for provider"
                );
            }
            window.count++;
        }
    }

    private IntegrationHttpResponse executeWithRetry(
            IntegrationHttpRequest request,
            IntegrationHttpPolicy policy
    ) {
        long deadlineMillis = clock.millis() + policy.totalBudgetSeconds() * 1000L;
        int maxAttempts = Math.max(1, policy.maxAttempts());

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            // Re-resolve and re-check the destination before every attempt.
            validateDestination(request, policy);
            if (clock.millis() >= deadlineMillis) {
                throw new IntegrationHttpException("TIMEOUT", "Total request budget exhausted");
            }

            IntegrationHttpResponse response;
            try {
                response = transport.send(
                        request,
                        policy.connectTimeoutMs(),
                        policy.readTimeoutMs(),
                        policy.maxResponseBytes()
                );
            } catch (IntegrationHttpException exception) {
                if (!RETRYABLE_CODES.contains(exception.errorCode())
                        || !request.idempotent()
                        || attempt == maxAttempts) {
                    throw exception;
                }
                if (!waitBeforeRetry(attempt, policy, null, deadlineMillis)) {
                    throw exception;
                }
                continue;
            }

            int status = response.status();
            if (status >= 200 && status < 300) {
                return response;
            }
            if (status >= 300 && status < 400) {
                throw new IntegrationHttpException(
                        "REDIRECT_BLOCKED",
                        "Upstream redirects are not followed"
                );
            }

            String errorCode = mapStatus(status);
            IntegrationHttpException failure = new IntegrationHttpException(
                    errorCode,
                    "Upstream request rejected with status " + status
            );
            if (!RETRYABLE_CODES.contains(errorCode)
                    || !request.idempotent()
                    || attempt == maxAttempts) {
                throw failure;
            }
            if (!waitBeforeRetry(attempt, policy, response, deadlineMillis)) {
                throw failure;
            }
        }

        throw new IntegrationHttpException("NETWORK", "Upstream request failed");
    }

    private boolean waitBeforeRetry(
            int attempt,
            IntegrationHttpPolicy policy,
            IntegrationHttpResponse response,
            long deadlineMillis
    ) {
        Duration delay = retryDelay(attempt, policy, response);
        if (clock.millis() + delay.toMillis() >= deadlineMillis) {
            return false;
        }
        sleeper.sleep(delay);
        return true;
    }

    private Duration retryDelay(
            int attempt,
            IntegrationHttpPolicy policy,
            IntegrationHttpResponse response
    ) {
        String retryAfter = response == null ? null : response.header("Retry-After");
        if (retryAfter != null && !retryAfter.isBlank()) {
            try {
                long seconds = Long.parseLong(retryAfter.trim());
                if (seconds >= 0) {
                    return Duration.ofSeconds(Math.min(seconds, MAX_RETRY_AFTER_SECONDS));
                }
            } catch (NumberFormatException ignored) {
                // Fall through to exponential backoff.
            }
        }
        long base = Math.max(1, policy.baseBackoffSeconds());
        long max = Math.max(base, policy.maxBackoffSeconds());
        long exponential = base << Math.min(attempt - 1, 20);
        long capped = Math.min(max, exponential);
        double jitter = 0.8 + 0.4 * random.nextDouble();
        long millis = Math.max(1L, Math.round(capped * 1000.0 * jitter));
        return Duration.ofMillis(millis);
    }

    private void validateDestination(
            IntegrationHttpRequest request,
            IntegrationHttpPolicy policy
    ) {
        URI uri = request.uri();
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IntegrationHttpException(
                    "SSRF_BLOCKED",
                    "Only https upstream URLs are allowed"
            );
        }
        if (uri.getUserInfo() != null) {
            throw new IntegrationHttpException(
                    "CREDENTIAL_IN_URL",
                    "Userinfo in upstream URL is not allowed"
            );
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IntegrationHttpException("SSRF_BLOCKED", "Upstream host is required");
        }
        if (!hostAllowed(host, policy.allowedHosts())) {
            throw new IntegrationHttpException(
                    "SSRF_BLOCKED",
                    "Upstream host is not on the provider allowlist"
            );
        }
        if (containsCredentialInQuery(uri.getRawQuery())) {
            throw new IntegrationHttpException(
                    "CREDENTIAL_IN_URL",
                    "Credentials must not be placed in the upstream URL"
            );
        }

        List<InetAddress> addresses;
        try {
            addresses = hostResolver.resolve(host);
        } catch (UnknownHostException exception) {
            throw new IntegrationHttpException(
                    "NETWORK",
                    "Unable to resolve upstream host",
                    exception
            );
        }
        if (addresses == null || addresses.isEmpty()) {
            throw new IntegrationHttpException("NETWORK", "Unable to resolve upstream host");
        }
        for (InetAddress address : addresses) {
            if (isBlockedAddress(address)) {
                throw new IntegrationHttpException(
                        "SSRF_BLOCKED",
                        "Upstream address is not allowed"
                );
            }
        }
    }

    static boolean hostAllowed(String host, Set<String> allowedHosts) {
        String lowerHost = host.toLowerCase(Locale.ROOT);
        for (String pattern : allowedHosts) {
            if (pattern == null || pattern.isBlank()) {
                continue;
            }
            String lowerPattern = pattern.toLowerCase(Locale.ROOT);
            if (lowerPattern.startsWith("*.")) {
                String suffix = lowerPattern.substring(1);
                if (lowerHost.endsWith(suffix) && lowerHost.length() > suffix.length()) {
                    return true;
                }
            } else if (lowerHost.equals(lowerPattern)) {
                return true;
            }
        }
        return false;
    }

    static boolean isBlockedAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            if (first == 0) {
                return true;                       // 0.0.0.0/8
            }
            if (first == 100 && second >= 64 && second <= 127) {
                return true;                       // 100.64.0.0/10 CGNAT
            }
            if (first == 169 && second == 254) {
                return true;                       // 169.254.0.0/16 link-local/metadata
            }
            if (first == 192 && second == 0 && (bytes[2] & 0xff) == 0) {
                return true;                       // 192.0.0.0/24 special purpose
            }
            if (first == 198 && (second == 18 || second == 19)) {
                return true;                       // 198.18.0.0/15 benchmarking
            }
            return false;
        }
        if (bytes.length == 16) {
            int first = bytes[0] & 0xff;
            if ((first & 0xfe) == 0xfc) {
                return true;                       // fc00::/7 unique local
            }
        }
        return false;
    }

    private static boolean containsCredentialInQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return false;
        }
        String lower = rawQuery.toLowerCase(Locale.ROOT);
        for (String marker : CREDENTIAL_QUERY_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    static String mapStatus(int status) {
        if (status == 401) {
            return "AUTH_FAILED";
        }
        if (status == 403) {
            return "FORBIDDEN";
        }
        if (status == 429) {
            return "RATE_LIMITED";
        }
        if (status >= 500) {
            return "UPSTREAM_5XX";
        }
        if (status >= 400) {
            return "INVALID_PAYLOAD";
        }
        return "UPSTREAM_5XX";
    }

    private static final class RateWindow {
        private long windowStartMillis;
        private int count;

        private RateWindow(long windowStartMillis) {
            this.windowStartMillis = windowStartMillis;
        }
    }
}
