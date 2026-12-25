package com.affiliateos.backend.identity.application;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Resend HTTP email provider.
 *
 * API credentials, message contents, provider response bodies and raw
 * exception messages must never be logged or exposed through failure codes.
 */
final class ResendEmailProvider implements EmailProvider {

    private static final URI RESEND_ENDPOINT =
            URI.create("https://api.resend.com/emails");

    private static final JsonMapper JSON_MAPPER =
            JsonMapper.builder(
                    JsonFactory.builder()
                            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                            .build()
            )
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final HttpClient httpClient;
    private final JsonMapper jsonMapper;
    private final URI endpoint;
    private final String apiKey;
    private final String from;
    private final Duration requestTimeout;

    ResendEmailProvider(
            HttpClient httpClient,
            JsonMapper jsonMapper,
            String apiKey,
            String from,
            Duration requestTimeout
    ) {
        this(
                httpClient,
                jsonMapper,
                RESEND_ENDPOINT,
                apiKey,
                from,
                requestTimeout
        );
    }

    /**
     * Package-private endpoint injection is reserved for local HTTP tests.
     * Production configuration must use the constructor with the fixed
     * Resend endpoint.
     */
    ResendEmailProvider(
            HttpClient httpClient,
            JsonMapper jsonMapper,
            URI endpoint,
            String apiKey,
            String from,
            Duration requestTimeout
    ) {
        this.httpClient = Objects.requireNonNull(
                httpClient,
                "HTTP client cannot be null"
        );
        this.jsonMapper = Objects.requireNonNull(
                jsonMapper,
                "JSON mapper cannot be null"
        );
        this.endpoint = Objects.requireNonNull(
                endpoint,
                "Endpoint cannot be null"
        );
        this.apiKey = requireNonBlank(apiKey, "API key");
        this.from = requireNonBlank(from, "Sender address");
        this.requestTimeout = Objects.requireNonNull(
                requestTimeout,
                "Request timeout cannot be null"
        );

        if (!"https".equalsIgnoreCase(endpoint.getScheme())
                && !isLoopbackHttpEndpoint(endpoint)) {
            throw new IllegalArgumentException(
                    "Resend endpoint must use HTTPS"
            );
        }

        if (requestTimeout.isZero() || requestTimeout.isNegative()) {
            throw new IllegalArgumentException(
                    "Request timeout must be positive"
            );
        }
    }

    @Override
    public EmailDeliveryResult send(EmailMessage message) {
        Objects.requireNonNull(message, "Email message cannot be null");

        final String requestBody;

        try {
            requestBody = jsonMapper.writeValueAsString(
                    createRequestPayload(message)
            );
        } catch (RuntimeException exception) {
            return EmailDeliveryResult.transientFailure(
                    "RESEND_REQUEST_SERIALIZATION_FAILED"
            );
        }

        final HttpRequest request;

        try {
            request = HttpRequest.newBuilder(endpoint)
                    .timeout(requestTimeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            requestBody,
                            StandardCharsets.UTF_8
                    ))
                    .build();
        } catch (RuntimeException exception) {
            return EmailDeliveryResult.permanentFailure(
                    "RESEND_INVALID_REQUEST_CONFIGURATION"
            );
        }

        final HttpResponse<String> response;

        try {
            response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(
                            StandardCharsets.UTF_8
                    )
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();

            return EmailDeliveryResult.transientFailure(
                    "RESEND_REQUEST_INTERRUPTED"
            );
        } catch (IOException exception) {
            return EmailDeliveryResult.transientFailure(
                    "RESEND_NETWORK_ERROR"
            );
        } catch (RuntimeException exception) {
            return EmailDeliveryResult.transientFailure(
                    "RESEND_HTTP_CLIENT_ERROR"
            );
        }

        return classifyResponse(response.statusCode(), response.body());
    }

    private Map<String, Object> createRequestPayload(EmailMessage message) {
        Map<String, Object> payload = new LinkedHashMap<>();

        payload.put("from", from);
        payload.put("to", message.recipient());
        payload.put("subject", message.subject());
        payload.put("text", message.textBody());

        if (message.htmlBody() != null) {
            payload.put("html", message.htmlBody());
        }

        return payload;
    }

    private EmailDeliveryResult classifyResponse(
            int statusCode,
            String responseBody
    ) {
        if (statusCode >= 200 && statusCode < 300) {
            return hasValidMessageId(responseBody)
                    ? EmailDeliveryResult.success()
                    : EmailDeliveryResult.transientFailure(
                            "RESEND_INVALID_SUCCESS_RESPONSE"
                    );
        }

        if (statusCode == 408) {
            return EmailDeliveryResult.transientFailure(
                    "RESEND_REQUEST_TIMEOUT"
            );
        }

        if (statusCode == 409) {
            return EmailDeliveryResult.transientFailure(
                    "RESEND_CONFLICT"
            );
        }

        if (statusCode == 429) {
            return EmailDeliveryResult.transientFailure(
                    "RESEND_RATE_LIMITED"
            );
        }

        if (statusCode >= 500 && statusCode <= 599) {
            return EmailDeliveryResult.transientFailure(
                    "RESEND_SERVER_ERROR"
            );
        }

        if (statusCode == 401 || statusCode == 403) {
            return EmailDeliveryResult.permanentFailure(
                    "RESEND_AUTHENTICATION_FAILED"
            );
        }

        if (statusCode == 400 || statusCode == 422) {
            return EmailDeliveryResult.permanentFailure(
                    "RESEND_REQUEST_REJECTED"
            );
        }

        if (statusCode >= 400 && statusCode <= 499) {
            return EmailDeliveryResult.permanentFailure(
                    "RESEND_CLIENT_ERROR"
            );
        }

        return EmailDeliveryResult.permanentFailure(
                "RESEND_UNEXPECTED_HTTP_STATUS"
        );
    }

    private boolean hasValidMessageId(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return false;
        }

        try {
            JsonNode root = jsonMapper.readTree(responseBody);

            if (root == null || !root.isObject()) {
                return false;
            }

            JsonNode id = root.get("id");

            return id != null
                    && id.isString()
                    && !id.stringValue().isBlank();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private static boolean isLoopbackHttpEndpoint(URI endpoint) {
        return "http".equalsIgnoreCase(endpoint.getScheme())
                && endpoint.getHost() != null
                && ("127.0.0.1".equals(endpoint.getHost())
                    || "localhost".equalsIgnoreCase(endpoint.getHost())
                    || "::1".equals(endpoint.getHost()));
    }

    private static String requireNonBlank(
            String value,
            String description
    ) {
        Objects.requireNonNull(
                value,
                description + " cannot be null"
        );

        if (value.isBlank()) {
            throw new IllegalArgumentException(
                    description + " cannot be blank"
            );
        }

        return value;
    }
}
