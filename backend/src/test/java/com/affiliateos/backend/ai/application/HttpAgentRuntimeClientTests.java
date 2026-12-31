package com.affiliateos.backend.ai.application;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HMAC + payload contract of the Java -> Python runtime client (4.8 §4.1 / §7.1), no Spring. */
class HttpAgentRuntimeClientTests {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final String SERVICE_ID = "affiliateos-java";
    private static final Instant FIXED_NOW = Instant.ofEpochSecond(1798700000L);

    private HttpServer server;
    private final AtomicReference<Captured> captured = new AtomicReference<>();

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private HttpAgentRuntimeClient client(int responseStatus) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] requestBody = exchange.getRequestBody().readAllBytes();
            captured.set(new Captured(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("X-AO-Service-Id"),
                    exchange.getRequestHeaders().getFirst("X-AO-Timestamp"),
                    exchange.getRequestHeaders().getFirst("X-AO-Nonce"),
                    exchange.getRequestHeaders().getFirst("X-AO-Signature"),
                    exchange.getRequestHeaders().getFirst("Idempotency-Key"),
                    requestBody));
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseStatus, response.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.start();
        AiRuntimeProperties properties = new AiRuntimeProperties();
        properties.setEnabled(true);
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.setServiceId(SERVICE_ID);
        properties.setHmacSecret(SECRET);
        properties.setReadTimeout(Duration.ofSeconds(5));
        return new HttpAgentRuntimeClient(properties, JsonMapper.builder().build(),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    }

    @Test
    void startRunSignsCanonicalRequestAndSendsRunIdAsIdempotencyKey() throws Exception {
        HttpAgentRuntimeClient client = client(202);
        UUID runId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        UUID agentVersionId = UUID.randomUUID();
        AgentRuntimeClient.RunStartCommand command = new AgentRuntimeClient.RunStartCommand(
                runId, taskId, workspaceId, agentVersionId, Map.of("brief", "hi"), Map.of("campaignId", "c1"),
                "Summarize hi", "gpt-test", Map.of("temperature", 0),
                List.of(new AgentRuntimeClient.ToolSpec("analytics.get_overview", "READ")),
                300, 1000L, new BigDecimal("0.5"));

        client.startRun(command);

        Captured request = captured.get();
        assertNotNull(request);
        assertEquals("POST", request.method());
        assertEquals("/internal/v1/runs", request.path());
        assertEquals(SERVICE_ID, request.serviceId());
        assertEquals(Long.toString(FIXED_NOW.getEpochSecond()), request.timestamp());
        assertEquals(32, request.nonce().length());
        assertEquals(runId.toString(), request.idempotencyKey());

        String expected = hmacHex(SERVICE_ID + "|" + request.timestamp() + "|" + request.nonce()
                + "|POST|/internal/v1/runs|" + sha256Hex(request.body()));
        assertEquals(expected, request.signature());

        Map<String, Object> body = JsonMapper.builder().build().readValue(
                new String(request.body(), StandardCharsets.UTF_8), Map.class);
        assertEquals(runId.toString(), body.get("runId"));
        assertEquals(taskId.toString(), body.get("taskId"));
        assertEquals(workspaceId.toString(), body.get("workspaceId"));
        assertEquals(agentVersionId.toString(), body.get("agentVersionId"));
        assertEquals("gpt-test", body.get("model"));
        assertEquals("Summarize hi", body.get("promptText"));
        assertEquals(300, ((Number) body.get("timeoutSeconds")).intValue());
        assertEquals(1000, ((Number) body.get("maxTokens")).intValue());
        List<Map<String, Object>> tools = (List<Map<String, Object>>) body.get("tools");
        assertEquals("analytics.get_overview", tools.getFirst().get("code"));
        assertEquals("READ", tools.getFirst().get("operationClass"));
    }

    @Test
    void controlCallsAreSignedPostWithoutIdempotencyKey() throws Exception {
        HttpAgentRuntimeClient client = client(200);
        UUID runId = UUID.randomUUID();
        client.cancelRun(runId);

        Captured request = captured.get();
        assertNotNull(request);
        assertEquals("POST", request.method());
        assertEquals("/internal/v1/runs/" + runId + "/cancel", request.path());
        assertNull(request.idempotencyKey());
        assertEquals(0, request.body().length);
        String expected = hmacHex(SERVICE_ID + "|" + request.timestamp() + "|" + request.nonce()
                + "|POST|" + request.path() + "|" + sha256Hex(new byte[0]));
        assertEquals(expected, request.signature());
        assertFalse(request.signature().isBlank());
    }

    @Test
    void fixedCrossLanguageVectorMatchesPythonSigning() {
        // Same vector asserted by agent/tests/test_signing.py (P2-3 cross-language contract).
        String signature = HttpAgentRuntimeClient.sign(
                "test-secret-value-0123456789", "affiliateos-java", "1798700000",
                "0123456789abcdef0123456789abcdef", "POST", "/internal/v1/runs",
                "{\"a\":1}".getBytes(StandardCharsets.UTF_8));
        assertEquals("e552e1b2563a88d05d9977e531c025d3085dcf69ccdfcc70bbb74df5cd3257ef", signature);
        assertEquals(
                "affiliateos-java|1798700000|0123456789abcdef0123456789abcdef|POST|/internal/v1/runs|"
                        + "015abd7f5cc57a2dd94b7590f04ad8084273905ee33ec5cebeae62276a97f862",
                HttpAgentRuntimeClient.canonical("affiliateos-java", "1798700000",
                        "0123456789abcdef0123456789abcdef", "POST", "/internal/v1/runs",
                        "{\"a\":1}".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void clientErrorsAreNotRetryableWhileRateLimitAndServerErrorsAre() throws Exception {
        HttpAgentRuntimeClient badRequest = client(400);
        AgentRuntimeClient.AgentRuntimeUnavailableException rejected = assertThrows(
                AgentRuntimeClient.AgentRuntimeUnavailableException.class,
                () -> badRequest.pauseRun(UUID.randomUUID()));
        assertEquals("AGENT_RUNTIME_REJECTED", rejected.errorCode());
        assertFalse(rejected.retryable());
        stopServer();

        HttpAgentRuntimeClient rateLimited = client(429);
        AgentRuntimeClient.AgentRuntimeUnavailableException limited = assertThrows(
                AgentRuntimeClient.AgentRuntimeUnavailableException.class,
                () -> rateLimited.pauseRun(UUID.randomUUID()));
        assertEquals("AGENT_RUNTIME_RATE_LIMITED", limited.errorCode());
        assertTrue(limited.retryable());
        stopServer();

        HttpAgentRuntimeClient serverError = client(500);
        AgentRuntimeClient.AgentRuntimeUnavailableException failed = assertThrows(
                AgentRuntimeClient.AgentRuntimeUnavailableException.class,
                () -> serverError.pauseRun(UUID.randomUUID()));
        assertEquals("AGENT_RUNTIME_ERROR", failed.errorCode());
        assertTrue(failed.retryable());
    }

    @Test
    void nonSuccessStatusBecomesRuntimeUnavailableWithErrorCode() throws Exception {
        HttpAgentRuntimeClient client = client(503);
        AgentRuntimeClient.AgentRuntimeUnavailableException exception = assertThrows(
                AgentRuntimeClient.AgentRuntimeUnavailableException.class,
                () -> client.pauseRun(UUID.randomUUID()));
        assertEquals("AGENT_RUNTIME_ERROR", exception.errorCode());
    }

    @Test
    void missingSecretOrBaseUrlFailsFast() {
        AiRuntimeProperties properties = new AiRuntimeProperties();
        properties.setEnabled(true);
        assertThrows(IllegalStateException.class,
                () -> new HttpAgentRuntimeClient(properties, JsonMapper.builder().build(), Clock.systemUTC()));
        properties.setBaseUrl("http://127.0.0.1:8081");
        properties.setHmacSecret("short");
        assertThrows(IllegalStateException.class,
                () -> new HttpAgentRuntimeClient(properties, JsonMapper.builder().build(), Clock.systemUTC()));
    }

    private record Captured(
            String method,
            String path,
            String serviceId,
            String timestamp,
            String nonce,
            String signature,
            String idempotencyKey,
            byte[] body
    ) {
    }

    private static String hmacHex(String canonical) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
    }

    private static String sha256Hex(byte[] body) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
    }
}
