package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.OutboxEvent;
import com.affiliateos.backend.automation.api.OutboxEventService;
import com.affiliateos.backend.automation.infrastructure.OutboxEventAppender;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class OutboxEventServiceImpl implements OutboxEventService {

    private static final Pattern EVENT_TYPE_PATTERN =
            Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*){2,3}$");
    private static final int MAX_PAYLOAD_BYTES = 16 * 1024;
    private static final int MAX_AGGREGATE_TYPE = 60;
    private static final int MAX_AGGREGATE_ID = 120;
    private static final int MAX_DEDUPE_KEY = 200;

    private final OutboxEventAppender appender;
    private final JsonMapper jsonMapper;

    public OutboxEventServiceImpl(OutboxEventAppender appender, JsonMapper jsonMapper) {
        this.appender = appender;
        this.jsonMapper = jsonMapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(OutboxEvent event) {
        Objects.requireNonNull(event, "event cannot be null");
        if (event.workspaceId() == null) {
            throw new IllegalArgumentException("workspaceId is required for outbox events");
        }
        String eventType = event.eventType();
        if (eventType == null || !EVENT_TYPE_PATTERN.matcher(eventType).matches()) {
            throw new IllegalArgumentException("eventType must match <module>.<aggregate>.<action>");
        }
        String aggregateType = requireBounded(event.aggregateType(), MAX_AGGREGATE_TYPE, "aggregateType");
        String aggregateId = requireBounded(event.aggregateId(), MAX_AGGREGATE_ID, "aggregateId");
        String dedupeKey = event.dedupeKey();
        if (dedupeKey != null && dedupeKey.isBlank()) {
            dedupeKey = null;
        }
        if (dedupeKey != null && dedupeKey.length() > MAX_DEDUPE_KEY) {
            throw new IllegalArgumentException("dedupeKey exceeds " + MAX_DEDUPE_KEY + " characters");
        }
        String payloadJson = serializePayload(event.payload());
        return appender.insert(event.workspaceId(), eventType, aggregateType, aggregateId, payloadJson, dedupeKey);
    }

    private String serializePayload(JsonNode payload) {
        if (payload == null || payload.isNull()) {
            return "{}";
        }
        if (!payload.isObject()) {
            throw new IllegalArgumentException("Outbox event payload must be a JSON object");
        }
        String json = jsonMapper.writeValueAsString(payload);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Outbox event payload exceeds 16 KB");
        }
        return json;
    }

    private static String requireBounded(String value, int maxLength, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(field + " exceeds " + maxLength + " characters");
        }
        return trimmed;
    }
}
