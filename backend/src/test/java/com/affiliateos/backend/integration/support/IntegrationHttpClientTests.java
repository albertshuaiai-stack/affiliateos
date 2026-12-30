package com.affiliateos.backend.integration.support;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntegrationHttpClientTests {

    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final InetAddress PUBLIC_ADDRESS = address("93.184.216.34");

    private final List<Duration> sleeps = new ArrayList<>();
    private final RecordingTransport transport = new RecordingTransport();
    private final IntegrationHttpClient client = new IntegrationHttpClient(
            transport,
            CLOCK,
            sleeps::add,
            host -> List.of(PUBLIC_ADDRESS)
    );

    @Test
    void shouldReturnSuccessfulResponseWithoutRetry() {
        transport.respond(200, 0, null);
        IntegrationHttpResponse response = client.execute(
                request("GET", "https://api.example.com/v1/ping", true),
                policy(3, 1, 60, null, Set.of("api.example.com"))
        );
        assertEquals(200, response.status());
        assertEquals(1, transport.calls);
        assertTrue(sleeps.isEmpty());
    }

    @Test
    void shouldRetryIdempotentGetOn5xxThenSucceed() {
        transport.respond(500, 0, null);
        transport.respond(503, 0, null);
        transport.respond(200, 0, null);
        IntegrationHttpResponse response = client.execute(
                request("GET", "https://api.example.com/v1/ping", true),
                policy(3, 1, 60, null, Set.of("api.example.com"))
        );
        assertEquals(200, response.status());
        assertEquals(3, transport.calls);
        assertEquals(2, sleeps.size());
    }

    @Test
    void shouldNotRetryNonIdempotentPost() {
        transport.respond(500, 0, null);
        IntegrationHttpException exception = assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(
                        request("POST", "https://api.example.com/v1/push", false),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        );
        assertEquals("UPSTREAM_5XX", exception.errorCode());
        assertEquals(1, transport.calls);
        assertTrue(sleeps.isEmpty());
    }

    @Test
    void shouldNotRetryClientErrorsExcept429() {
        transport.respond(400, 0, null);
        IntegrationHttpException exception = assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(
                        request("GET", "https://api.example.com/v1/ping", true),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        );
        assertEquals("INVALID_PAYLOAD", exception.errorCode());
        assertEquals(1, transport.calls);
    }

    @Test
    void shouldMapAuthenticationAndPermissionFailuresWithoutRetry() {
        transport.respond(401, 0, null);
        assertEquals("AUTH_FAILED", assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(
                        request("GET", "https://api.example.com/v1/ping", true),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        ).errorCode());

        RecordingTransport otherTransport = new RecordingTransport();
        otherTransport.respond(403, 0, null);
        IntegrationHttpClient otherClient = new IntegrationHttpClient(
                otherTransport, CLOCK, sleeps::add, host -> List.of(PUBLIC_ADDRESS));
        assertEquals("FORBIDDEN", assertThrows(
                IntegrationHttpException.class,
                () -> otherClient.execute(
                        request("GET", "https://api.example.com/v1/ping", true),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        ).errorCode());
        assertEquals(1, otherTransport.calls);
    }

    @Test
    void shouldHonorRetryAfterHeader() {
        transport.respond(429, 0, "7");
        transport.respond(200, 0, null);
        IntegrationHttpResponse response = client.execute(
                request("GET", "https://api.example.com/v1/ping", true),
                policy(3, 1, 60, null, Set.of("api.example.com"))
        );
        assertEquals(200, response.status());
        assertEquals(2, transport.calls);
        assertEquals(List.of(Duration.ofSeconds(7)), sleeps);
    }

    @Test
    void shouldCapRetryAfterAt120Seconds() {
        transport.respond(429, 0, "500");
        transport.respond(200, 0, null);
        IntegrationHttpResponse response = client.execute(
                request("GET", "https://api.example.com/v1/ping", true),
                new IntegrationHttpPolicy(
                        "api", Set.of("api.example.com"), 3, 1, 60,
                        5000, 15000, 300, 1024, 4, null
                )
        );
        assertEquals(200, response.status());
        assertEquals(List.of(Duration.ofSeconds(120)), sleeps);
    }

    @Test
    void shouldGiveUpAfterMaxAttempts() {
        transport.respond(500, 0, null);
        transport.respond(500, 0, null);
        IntegrationHttpException exception = assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(
                        request("GET", "https://api.example.com/v1/ping", true),
                        policy(2, 1, 60, null, Set.of("api.example.com"))
                )
        );
        assertEquals("UPSTREAM_5XX", exception.errorCode());
        assertEquals(2, transport.calls);
    }

    @Test
    void shouldMapTimeoutAndNetworkErrorsAndRetryOnlyIdempotent() {
        transport.fail(new IntegrationHttpException("TIMEOUT", "timeout"));
        transport.respond(200, 0, null);
        IntegrationHttpResponse response = client.execute(
                request("GET", "https://api.example.com/v1/ping", true),
                policy(2, 1, 60, null, Set.of("api.example.com"))
        );
        assertEquals(200, response.status());
        assertEquals(2, transport.calls);

        RecordingTransport networkTransport = new RecordingTransport();
        networkTransport.fail(new IntegrationHttpException("NETWORK", "network"));
        IntegrationHttpClient networkClient = new IntegrationHttpClient(
                networkTransport, CLOCK, sleeps::add, host -> List.of(PUBLIC_ADDRESS));
        assertEquals("NETWORK", assertThrows(
                IntegrationHttpException.class,
                () -> networkClient.execute(
                        request("POST", "https://api.example.com/v1/push", false),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        ).errorCode());
        assertEquals(1, networkTransport.calls);
    }

    @Test
    void shouldNotRetryOversizedResponses() {
        transport.fail(new IntegrationHttpException("RESPONSE_TOO_LARGE", "too large"));
        assertEquals("RESPONSE_TOO_LARGE", assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(
                        request("GET", "https://api.example.com/v1/ping", true),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        ).errorCode());
        assertEquals(1, transport.calls);
    }

    @Test
    void shouldBlockRedirects() {
        transport.respond(302, 0, null);
        assertEquals("REDIRECT_BLOCKED", assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(
                        request("GET", "https://api.example.com/v1/ping", true),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        ).errorCode());
        assertEquals(1, transport.calls);
    }

    @Test
    void shouldBlockNonHttpsAndDisallowedHosts() {
        assertThrows(IntegrationHttpException.class, () -> client.execute(
                request("GET", "http://api.example.com/v1/ping", true),
                policy(3, 1, 60, null, Set.of("api.example.com"))
        ));
        assertThrows(IntegrationHttpException.class, () -> client.execute(
                request("GET", "https://evil.example.net/v1/ping", true),
                policy(3, 1, 60, null, Set.of("api.example.com"))
        ));
        assertThrows(IntegrationHttpException.class, () -> client.execute(
                request("GET", "https://api.example.com/v1/ping", true),
                policy(3, 1, 60, null, Set.of())
        ));
        assertEquals(0, transport.calls);
    }

    @Test
    void shouldAllowWildcardSubdomainHostsOnly() {
        transport.respond(200, 0, null);
        IntegrationHttpResponse response = client.execute(
                request("GET", "https://googleads.googleapis.com/v1/customers", true),
                policy(3, 1, 60, null, Set.of("*.googleapis.com"))
        );
        assertEquals(200, response.status());

        IntegrationHttpException exception = assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(
                        request("GET", "https://googleapis.com/v1/customers", true),
                        policy(3, 1, 60, null, Set.of("*.googleapis.com"))
                )
        );
        assertEquals("SSRF_BLOCKED", exception.errorCode());
    }

    @Test
    void shouldBlockPrivateLoopbackLinkLocalAndMetadataAddresses() {
        List<String> blocked = List.of(
                "127.0.0.1",
                "10.0.0.5",
                "172.16.0.1",
                "192.168.1.1",
                "169.254.169.254",
                "0.0.0.0",
                "100.64.0.1",
                "::1",
                "fc00::1",
                "fe80::1"
        );
        for (String literal : blocked) {
            InetAddress address = address(literal);
            IntegrationHttpClient blockedClient = new IntegrationHttpClient(
                    transport,
                    CLOCK,
                    sleeps::add,
                    host -> List.of(address)
            );
            IntegrationHttpException exception = assertThrows(
                    IntegrationHttpException.class,
                    () -> blockedClient.execute(
                            request("GET", "https://api.example.com/v1/ping", true),
                            policy(3, 1, 60, null, Set.of("api.example.com"))
                    ),
                    "expected blocked address " + literal
            );
            assertEquals("SSRF_BLOCKED", exception.errorCode(), literal);
        }
        assertEquals(0, transport.calls);
    }

    @Test
    void shouldFailClosedWhenHostCannotBeResolved() {
        IntegrationHttpClient failingResolver = new IntegrationHttpClient(
                transport,
                CLOCK,
                sleeps::add,
                host -> {
                    throw new UnknownHostException(host);
                }
        );
        IntegrationHttpException exception = assertThrows(
                IntegrationHttpException.class,
                () -> failingResolver.execute(
                        request("GET", "https://api.example.com/v1/ping", true),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        );
        assertEquals("NETWORK", exception.errorCode());
        assertEquals(0, transport.calls);
    }

    @Test
    void shouldRejectCredentialsInUrl() {
        assertEquals("CREDENTIAL_IN_URL", assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(
                        request("GET", "https://api.example.com/v1/ping?access_token=abc", true),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        ).errorCode());
        assertEquals("CREDENTIAL_IN_URL", assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(
                        request("GET", "https://user:pass@api.example.com/v1/ping", true),
                        policy(3, 1, 60, null, Set.of("api.example.com"))
                )
        ).errorCode());
        assertEquals(0, transport.calls);
    }

    @Test
    void shouldEnforceLocalPerMinuteRateLimit() {
        transport.respond(200, 0, null);
        transport.respond(200, 0, null);
        IntegrationHttpPolicy limited = policy(3, 1, 60, 1, Set.of("api.example.com"));
        IntegrationHttpRequest request = request(
                "GET", "https://api.example.com/v1/ping", true);

        assertEquals(200, client.execute(request, limited).status());
        IntegrationHttpException exception = assertThrows(
                IntegrationHttpException.class,
                () -> client.execute(request, limited)
        );
        assertEquals("RATE_LIMITED", exception.errorCode());
        assertEquals(1, transport.calls);
    }

    private static IntegrationHttpRequest request(
            String method,
            String url,
            boolean idempotent
    ) {
        return new IntegrationHttpRequest(
                method,
                URI.create(url),
                Map.of("Authorization", "Bearer test"),
                null,
                idempotent
        );
    }

    private static IntegrationHttpPolicy policy(
            int maxAttempts,
            int baseBackoffSeconds,
            int maxBackoffSeconds,
            Integer rateLimitPerMinute,
            Set<String> allowedHosts
    ) {
        return new IntegrationHttpPolicy(
                "api",
                allowedHosts,
                maxAttempts,
                baseBackoffSeconds,
                maxBackoffSeconds,
                5000,
                15000,
                30,
                1024,
                4,
                rateLimitPerMinute
        );
    }

    private static InetAddress address(String literal) {
        try {
            return InetAddress.getByName(literal);
        } catch (UnknownHostException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static final class RecordingTransport implements HttpTransport {

        private final Deque<Object> scripted = new ArrayDeque<>();
        private int calls;

        void respond(int status, int delayMillis, String retryAfter) {
            Map<String, List<String>> headers = retryAfter == null
                    ? Map.of()
                    : Map.of("Retry-After", List.of(retryAfter));
            scripted.add(new IntegrationHttpResponse(
                    status,
                    headers,
                    "{}".getBytes(StandardCharsets.UTF_8)
            ));
        }

        void fail(RuntimeException exception) {
            scripted.add(exception);
        }

        @Override
        public IntegrationHttpResponse send(
                IntegrationHttpRequest request,
                int connectTimeoutMs,
                int readTimeoutMs,
                int maxResponseBytes
        ) {
            calls++;
            Object next = scripted.removeFirst();
            if (next instanceof RuntimeException exception) {
                throw exception;
            }
            return (IntegrationHttpResponse) next;
        }
    }
}
