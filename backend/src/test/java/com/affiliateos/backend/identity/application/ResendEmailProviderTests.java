package com.affiliateos.backend.identity.application;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ResendEmailProviderTests {

    private static final String API_KEY = "re_test_dummy_key";
    private static final String FROM = "AffiliateOS <noreply@example.com>";

    private static final JsonMapper JSON_MAPPER =
            JsonMapper.builder().build();

    @Test
    void shouldSendCorrectRequestAndAcceptValidSuccessResponse() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();

        try (TestServer server = new TestServer(exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            requestBody.set(new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8
            ));

            respond(exchange, 200, "{\"id\":\"email_test_123\"}");
        })) {
            ResendEmailProvider provider = provider(server.endpoint());

            EmailDeliveryResult result = provider.send(
                    new EmailMessage(
                            "recipient@example.com",
                            "Verification subject",
                            "Plain text body",
                            null
                    )
            );

            assertEquals(EmailDeliveryResult.Status.SUCCESS, result.status());
            assertNull(result.failureCode());

            assertEquals("Bearer " + API_KEY, authorization.get());
            assertEquals("application/json", contentType.get());

            JsonNode payload = JSON_MAPPER.readTree(requestBody.get());

            assertEquals(FROM, payload.get("from").stringValue());
            assertEquals("recipient@example.com", payload.get("to").stringValue());
            assertEquals("Verification subject", payload.get("subject").stringValue());
            assertEquals("Plain text body", payload.get("text").stringValue());
            assertFalse(payload.has("html"));
        }
    }

    @Test
    void shouldIncludeHtmlWhenMessageContainsHtmlBody() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();

        try (TestServer server = new TestServer(exchange -> {
            requestBody.set(new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8
            ));

            respond(exchange, 200, "{\"id\":\"email_test_123\"}");
        })) {
            EmailDeliveryResult result = provider(server.endpoint()).send(
                    new EmailMessage(
                            "recipient@example.com",
                            "Subject",
                            "Text body",
                            "<p>Hello</p>"
                    )
            );

            assertEquals(EmailDeliveryResult.Status.SUCCESS, result.status());

            JsonNode payload = JSON_MAPPER.readTree(requestBody.get());
            assertEquals("<p>Hello</p>", payload.get("html").stringValue());
        }
    }

    @Test
    void shouldRejectSuccessResponseWithoutMessageId() throws Exception {
        try (TestServer server = new TestServer(
                exchange -> respond(exchange, 200, "{}")
        )) {
            EmailDeliveryResult result = send(server.endpoint());

            assertEquals(
                    EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                    result.status()
            );
            assertEquals(
                    "RESEND_INVALID_SUCCESS_RESPONSE",
                    result.failureCode()
            );
        }
    }

    @Test
    void shouldRejectSuccessResponseWithBlankMessageId() throws Exception {
        try (TestServer server = new TestServer(
                exchange -> respond(exchange, 200, "{\"id\":\" \"}")
        )) {
            EmailDeliveryResult result = send(server.endpoint());

            assertEquals(
                    EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                    result.status()
            );
            assertEquals(
                    "RESEND_INVALID_SUCCESS_RESPONSE",
                    result.failureCode()
            );
        }
    }

    @Test
    void shouldRejectMalformedSuccessResponse() throws Exception {
        try (TestServer server = new TestServer(
                exchange -> respond(exchange, 200, "not-json")
        )) {
            EmailDeliveryResult result = send(server.endpoint());

            assertEquals(
                    EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                    result.status()
            );
            assertEquals(
                    "RESEND_INVALID_SUCCESS_RESPONSE",
                    result.failureCode()
            );
        }
    }

    @Test
    void shouldClassifyAuthenticationFailureAsPermanent() throws Exception {
        assertStatus(
                401,
                EmailDeliveryResult.Status.PERMANENT_FAILURE,
                "RESEND_AUTHENTICATION_FAILED"
        );

        assertStatus(
                403,
                EmailDeliveryResult.Status.PERMANENT_FAILURE,
                "RESEND_AUTHENTICATION_FAILED"
        );
    }

    @Test
    void shouldClassifyRejectedRequestsAsPermanent() throws Exception {
        assertStatus(
                400,
                EmailDeliveryResult.Status.PERMANENT_FAILURE,
                "RESEND_REQUEST_REJECTED"
        );

        assertStatus(
                422,
                EmailDeliveryResult.Status.PERMANENT_FAILURE,
                "RESEND_REQUEST_REJECTED"
        );
    }

    @Test
    void shouldClassifyRateLimitAndServerErrorsAsTransient() throws Exception {
        assertStatus(
                408,
                EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                "RESEND_REQUEST_TIMEOUT"
        );

        assertStatus(
                409,
                EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                "RESEND_CONFLICT"
        );

        assertStatus(
                429,
                EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                "RESEND_RATE_LIMITED"
        );

        assertStatus(
                500,
                EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                "RESEND_SERVER_ERROR"
        );

        assertStatus(
                503,
                EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                "RESEND_SERVER_ERROR"
        );
    }

    @Test
    void shouldNotExposeProviderResponseBodyInFailureCode() throws Exception {
        String sensitiveResponse = "{\"message\":\"secret-provider-detail\"}";

        try (TestServer server = new TestServer(
                exchange -> respond(exchange, 500, sensitiveResponse)
        )) {
            EmailDeliveryResult result = send(server.endpoint());

            assertEquals(
                    EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                    result.status()
            );
            assertEquals("RESEND_SERVER_ERROR", result.failureCode());
            assertFalse(result.failureCode().contains("secret-provider-detail"));
            assertFalse(result.failureCode().contains(API_KEY));
        }
    }

    @Test
    void shouldReturnTransientFailureWhenConnectionCannotBeEstablished() throws Exception {
        HttpServer stoppedServer = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        int port = stoppedServer.getAddress().getPort();
        stoppedServer.stop(0);

        EmailDeliveryResult result = send(
                URI.create("http://127.0.0.1:" + port + "/emails")
        );

        assertEquals(
                EmailDeliveryResult.Status.TRANSIENT_FAILURE,
                result.status()
        );
        assertEquals("RESEND_NETWORK_ERROR", result.failureCode());
    }

    private void assertStatus(
            int httpStatus,
            EmailDeliveryResult.Status expectedStatus,
            String expectedFailureCode
    ) throws Exception {
        try (TestServer server = new TestServer(
                exchange -> respond(exchange, httpStatus, "{}")
        )) {
            EmailDeliveryResult result = send(server.endpoint());

            assertEquals(expectedStatus, result.status());
            assertEquals(expectedFailureCode, result.failureCode());
        }
    }

    private EmailDeliveryResult send(URI endpoint) {
        return provider(endpoint).send(
                new EmailMessage(
                        "recipient@example.com",
                        "Subject",
                        "Text body",
                        null
                )
        );
    }

    private ResendEmailProvider provider(URI endpoint) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        return new ResendEmailProvider(
                client,
                JSON_MAPPER,
                endpoint,
                API_KEY,
                FROM,
                Duration.ofSeconds(3)
        );
    }

    private static void respond(
            HttpExchange exchange,
            int status,
            String body
    ) throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json"
        );

        exchange.sendResponseHeaders(status, response.length);

        try (var output = exchange.getResponseBody()) {
            output.write(response);
        }
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }

    private static final class TestServer implements AutoCloseable {

        private final HttpServer server;

        private TestServer(ExchangeHandler handler) throws IOException {
            server = HttpServer.create(
                    new InetSocketAddress("127.0.0.1", 0),
                    0
            );

            server.createContext("/emails", handler::handle);
            server.start();
        }

        private URI endpoint() {
            return URI.create(
                    "http://127.0.0.1:"
                            + server.getAddress().getPort()
                            + "/emails"
            );
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
