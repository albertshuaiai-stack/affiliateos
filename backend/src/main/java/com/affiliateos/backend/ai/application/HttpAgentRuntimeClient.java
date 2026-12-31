package com.affiliateos.backend.ai.application;

import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * HMAC-signed HTTP client for the Python Agent runtime (4.8 §4.1 / §7.1).
 *
 * Headers: X-AO-Service-Id, X-AO-Timestamp (epoch seconds), X-AO-Nonce
 * (32 hex), X-AO-Signature = hex(hmac_sha256(secret,
 * "service|timestamp|nonce|METHOD|path|sha256(body) hex"))), plus
 * Idempotency-Key on run start (= runId).
 *
 * Every non-2xx response, timeout or transport failure becomes
 * AgentRuntimeUnavailableException so the worker can classify and retry.
 */
public class HttpAgentRuntimeClient implements AgentRuntimeClient {

    private static final String HEADER_SERVICE = "X-AO-Service-Id";
    private static final String HEADER_TIMESTAMP = "X-AO-Timestamp";
    private static final String HEADER_NONCE = "X-AO-Nonce";
    private static final String HEADER_SIGNATURE = "X-AO-Signature";
    private static final String HEADER_IDEMPOTENCY = "Idempotency-Key";

    private final String baseUrl;
    private final String serviceId;
    private final String hmacSecret;
    private final Duration readTimeout;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final HttpClient httpClient;
    private final SecureRandom secureRandom = new SecureRandom();

    public HttpAgentRuntimeClient(AiRuntimeProperties properties, JsonMapper jsonMapper, Clock clock) {
        String base = properties.getBaseUrl() == null ? "" : properties.getBaseUrl().trim();
        if (base.isEmpty()) {
            throw new IllegalStateException("affiliateos.ai.runtime.base-url is required when the AI runtime is enabled");
        }
        if (properties.getServiceId() == null || properties.getServiceId().isBlank()) {
            throw new IllegalStateException("affiliateos.ai.runtime.service-id is required");
        }
        if (properties.getHmacSecret() == null || properties.getHmacSecret().length() < 16) {
            throw new IllegalStateException("affiliateos.ai.runtime.hmac-secret (>= 16 chars) is required");
        }
        this.baseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.serviceId = properties.getServiceId();
        this.hmacSecret = properties.getHmacSecret();
        this.readTimeout = properties.getReadTimeout() == null ? Duration.ofSeconds(120) : properties.getReadTimeout();
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getConnectTimeout() == null ? Duration.ofSeconds(5) : properties.getConnectTimeout())
                .build();
    }

    @Override
    public void startRun(RunStartCommand command) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runId", command.runId().toString());
        body.put("taskId", command.taskId().toString());
        body.put("workspaceId", command.workspaceId().toString());
        body.put("agentVersionId", command.agentVersionId().toString());
        body.put("input", command.input());
        body.put("context", command.context());
        if (command.promptText() != null) {
            body.put("promptText", command.promptText());
        }
        body.put("model", command.model());
        body.put("modelParams", command.modelParams() == null ? Map.of() : command.modelParams());
        body.put("tools", toolsPayload(command.tools()));
        body.put("timeoutSeconds", command.timeoutSeconds());
        if (command.maxTokens() != null) {
            body.put("maxTokens", command.maxTokens());
        }
        if (command.maxCost() != null) {
            body.put("maxCost", command.maxCost());
        }
        post("/internal/v1/runs", jsonMapper.writeValueAsString(body), command.runId().toString(), "start");
    }

    @Override
    public void cancelRun(UUID runId) {
        post("/internal/v1/runs/" + runId + "/cancel", "", null, "cancel");
    }

    @Override
    public void pauseRun(UUID runId) {
        post("/internal/v1/runs/" + runId + "/pause", "", null, "pause");
    }

    @Override
    public void resumeRun(UUID runId) {
        post("/internal/v1/runs/" + runId + "/resume", "", null, "resume");
    }

    private List<Map<String, Object>> toolsPayload(List<ToolSpec> tools) {
        if (tools == null) {
            return List.of();
        }
        return tools.stream().map(tool -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", tool.code());
            item.put("operationClass", tool.operationClass());
            return item;
        }).toList();
    }

    private void post(String path, String body, String idempotencyKey, String action) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        String nonce = nonce();
        String signature = sign(hmacSecret, serviceId, timestamp, nonce, "POST", path, bytes);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(readTimeout)
                .header("Content-Type", "application/json")
                .header(HEADER_SERVICE, serviceId)
                .header(HEADER_TIMESTAMP, timestamp)
                .header(HEADER_NONCE, nonce)
                .header(HEADER_SIGNATURE, signature);
        if (idempotencyKey != null) {
            builder.header(HEADER_IDEMPOTENCY, idempotencyKey);
        }
        builder.POST(bytes.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(bytes));
        try {
            HttpResponse<byte[]> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return;
            }
            if (status == 429) {
                throw new AgentRuntimeUnavailableException(
                        "AGENT_RUNTIME_RATE_LIMITED", "AI runtime " + action + " rate limited (HTTP 429)", true);
            }
            if (status >= 500) {
                throw new AgentRuntimeUnavailableException(
                        "AGENT_RUNTIME_ERROR", "AI runtime " + action + " returned HTTP " + status, true);
            }
            // 4xx other than 429: contract/auth/permission rejection - do not retry.
            throw new AgentRuntimeUnavailableException(
                    "AGENT_RUNTIME_REJECTED", "AI runtime " + action + " rejected the request (HTTP " + status + ")", false);
        } catch (java.net.http.HttpTimeoutException exception) {
            throw new AgentRuntimeUnavailableException("AGENT_RUNTIME_TIMEOUT", "AI runtime " + action + " timed out", exception);
        } catch (java.io.IOException exception) {
            throw new AgentRuntimeUnavailableException("AGENT_RUNTIME_UNAVAILABLE", "AI runtime " + action + " failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AgentRuntimeUnavailableException("AGENT_RUNTIME_UNAVAILABLE", "AI runtime " + action + " interrupted", exception);
        }
    }

    private String nonce() {
        byte[] random = new byte[16];
        secureRandom.nextBytes(random);
        return HexFormat.of().formatHex(random);
    }

    /** Canonical string shared with the Python service (design 4.8 §7.1). */
    static String canonical(String serviceId, String timestamp, String nonce, String method, String path, byte[] body) {
        return String.join("|", serviceId, timestamp, nonce, method.toUpperCase(java.util.Locale.ROOT), path, sha256Hex(body));
    }

    static String sign(String secret, String serviceId, String timestamp, String nonce, String method, String path, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(canonical(serviceId, timestamp, nonce, method, path, body).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HmacSHA256 unavailable", exception);
        }
    }

    static String sha256Hex(byte[] body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(body == null ? new byte[0] : body));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
