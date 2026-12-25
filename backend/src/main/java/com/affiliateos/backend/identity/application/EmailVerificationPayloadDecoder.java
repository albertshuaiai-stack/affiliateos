package com.affiliateos.backend.identity.application;

import org.springframework.stereotype.Component;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Strictly decodes the encrypted email verification outbox payload.
 *
 * Only schema version 1 is supported.
 * Raw verification tokens must never be logged or included in exceptions.
 */
@Component
public class EmailVerificationPayloadDecoder {

    private static final int SUPPORTED_SCHEMA_VERSION = 1;

    private static final JsonMapper STRICT_JSON_MAPPER =
            JsonMapper.builder(
                    JsonFactory.builder()
                            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                            .build()
            )
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private static final Set<String> EXPECTED_FIELDS = Set.of(
            "schemaVersion",
            "userId",
            "verificationToken"
    );

    public DecodedPayload decode(
            byte[] plaintext,
            UUID expectedAggregateId
    ) {
        Objects.requireNonNull(
                plaintext,
                "Payload plaintext cannot be null"
        );

        Objects.requireNonNull(
                expectedAggregateId,
                "Expected aggregate ID cannot be null"
        );

        if (plaintext.length == 0) {
            throw invalidPayload();
        }

        final JsonNode root;

        try {
            root = STRICT_JSON_MAPPER.readTree(plaintext);
        } catch (RuntimeException exception) {
            throw invalidPayload();
        }

        if (root == null || !root.isObject()) {
            throw invalidPayload();
        }

        if (root.size() != EXPECTED_FIELDS.size()) {
            throw invalidPayload();
        }

        if (!root.propertyNames().equals(EXPECTED_FIELDS)) {
            throw invalidPayload();
        }

        JsonNode schemaVersionNode = root.get("schemaVersion");
        JsonNode userIdNode = root.get("userId");
        JsonNode tokenNode = root.get("verificationToken");

        if (schemaVersionNode == null
                || !schemaVersionNode.isIntegralNumber()
                || !Integer.toString(SUPPORTED_SCHEMA_VERSION)
                        .equals(schemaVersionNode.numberValue().toString())) {
            throw invalidPayload();
        }

        if (userIdNode == null || !userIdNode.isString()) {
            throw invalidPayload();
        }

        if (tokenNode == null
                || !tokenNode.isString()
                || tokenNode.stringValue().isBlank()) {
            throw invalidPayload();
        }

        final UUID payloadUserId;

        try {
            payloadUserId = UUID.fromString(userIdNode.stringValue());
        } catch (IllegalArgumentException exception) {
            throw invalidPayload();
        }

        if (!expectedAggregateId.equals(payloadUserId)) {
            throw invalidPayload();
        }

        return new DecodedPayload(
                payloadUserId,
                tokenNode.stringValue()
        );
    }

    private static IllegalArgumentException invalidPayload() {
        return new IllegalArgumentException(
                "Email verification outbox payload is invalid"
        );
    }

    public record DecodedPayload(
            UUID userId,
            String verificationToken
    ) {
        public DecodedPayload {
            Objects.requireNonNull(userId, "User ID cannot be null");

            if (verificationToken == null || verificationToken.isBlank()) {
                throw invalidPayload();
            }
        }
    }
}
