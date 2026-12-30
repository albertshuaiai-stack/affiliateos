package com.affiliateos.backend.audit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Append-only audit log entry (4.12.1 extension of the V4 table).
 *
 * <p>Existing successful actions keep their behaviour: {@link #successful}
 * records outcome {@code SUCCESS} with actor type {@code USER}. 4.12 adds
 * failure/denied records, {@code actor_type} (USER/SYSTEM/AGENT),
 * {@code agent_run_id}, {@code correlation_id} and the request origin
 * (IP address, user agent). Metadata is copied defensively, validated
 * (sensitive key names and oversized string values are rejected) and exposed
 * read-only.</p>
 */
@Entity
@Table(name = "audit_logs")
public class AuditLog {

    private static final String SUCCESS = "SUCCESS";
    private static final String FAILURE = "FAILURE";
    private static final String DENIED = "DENIED";
    private static final String ACTOR_USER = "USER";
    private static final String ACTOR_SYSTEM = "SYSTEM";
    private static final String ACTOR_AGENT = "AGENT";

    private static final int MAX_KEY_LENGTH = 64;
    private static final int MAX_STRING_VALUE_LENGTH = 500;
    private static final int MAX_METADATA_DEPTH = 8;

    private static final List<String> FORBIDDEN_KEY_SUBSTRINGS = List.of(
            "password",
            "secret",
            "email",
            "authorization",
            "cookie",
            "apikey",
            "privatekey",
            "accesstoken",
            "refreshtoken",
            "idtoken",
            "sessiontoken",
            "invitationtoken",
            "verificationtoken",
            "webhooktoken",
            "signingsecret",
            "clientsecret",
            "ciphertext",
            "payloadciphertext"
    );
    private static final Set<String> ALLOWED_TOKEN_KEYS = Set.of("tokenversion");
    private static final Set<String> ALLOWED_CREDENTIAL_KEYS = Set.of(
            "credentialversion",
            "credentialkind"
    );

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

    @Column(name = "actor_type", nullable = false, length = 20)
    private String actorType = ACTOR_USER;

    @Column(name = "agent_run_id")
    private UUID agentRunId;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "action", nullable = false, length = 120)
    private String action;

    @Column(name = "resource_type", length = 100)
    private String resourceType;

    @Column(name = "resource_id", length = 128)
    private String resourceId;

    @Column(name = "outcome", nullable = false, length = 20)
    private String outcome = SUCCESS;

    @ColumnTransformer(read = "host(ip_address)", write = "?::inet")
    @Column(name = "ip_address")
    private String ipAddress;

    @Column(name = "user_agent", length = 1024)
    private String userAgent;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> metadata = new LinkedHashMap<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditLog() {
    }

    private AuditLog(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            String outcome,
            String actorType,
            UUID agentRunId,
            String correlationId,
            String ipAddress,
            String userAgent,
            Map<String, Object> metadata
    ) {
        this.actorUserId = actorUserId;
        this.workspaceId = workspaceId;
        this.action = requireText(action, 120, "action");
        this.resourceType = optionalText(resourceType, 100, "resourceType");
        this.resourceId = optionalText(resourceId, 128, "resourceId");
        this.outcome = outcome;
        this.actorType = actorType;
        this.agentRunId = agentRunId;
        this.correlationId = optionalText(correlationId, 64, "correlationId");
        this.ipAddress = optionalText(ipAddress, 64, "ipAddress");
        this.userAgent = optionalText(userAgent, 1024, "userAgent");
        this.metadata = immutableMap(metadata);
    }

    public static AuditLog successful(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata
    ) {
        return successful(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata,
                null,
                null,
                null,
                null,
                null
        );
    }

    public static AuditLog successful(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata,
            String actorType,
            UUID agentRunId,
            String correlationId,
            String ipAddress,
            String userAgent
    ) {
        return new AuditLog(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                SUCCESS,
                actorType == null ? ACTOR_USER : requireActorType(actorType),
                agentRunId,
                correlationId,
                ipAddress,
                userAgent,
                metadata
        );
    }

    public static AuditLog failure(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata
    ) {
        return failure(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata,
                null,
                null,
                null,
                null,
                null
        );
    }

    public static AuditLog failure(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata,
            String actorType,
            UUID agentRunId,
            String correlationId,
            String ipAddress,
            String userAgent
    ) {
        return new AuditLog(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                FAILURE,
                actorType == null
                        ? (actorUserId == null ? ACTOR_SYSTEM : ACTOR_USER)
                        : requireActorType(actorType),
                agentRunId,
                correlationId,
                ipAddress,
                userAgent,
                metadata
        );
    }

    public static AuditLog denied(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata
    ) {
        return denied(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata,
                null,
                null,
                null,
                null,
                null
        );
    }

    public static AuditLog denied(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata,
            String actorType,
            UUID agentRunId,
            String correlationId,
            String ipAddress,
            String userAgent
    ) {
        return new AuditLog(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                DENIED,
                actorType == null
                        ? (actorUserId == null ? ACTOR_SYSTEM : ACTOR_USER)
                        : requireActorType(actorType),
                agentRunId,
                correlationId,
                ipAddress,
                userAgent,
                metadata
        );
    }

    private static String requireActorType(String actorType) {
        String normalized = actorType.trim().toUpperCase(Locale.ROOT);
        if (!ACTOR_USER.equals(normalized)
                && !ACTOR_SYSTEM.equals(normalized)
                && !ACTOR_AGENT.equals(normalized)) {
            throw new IllegalArgumentException(
                    "actorType must be one of USER, SYSTEM, AGENT"
            );
        }
        return normalized;
    }

    private static Map<String, Object> immutableMap(
            Map<String, Object> source
    ) {
        Objects.requireNonNull(source, "metadata cannot be null");

        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            Objects.requireNonNull(key, "metadata keys cannot be null");
            validateMetadataKey(key);
            copy.put(key, immutableValue(value, 1));
        });

        return Collections.unmodifiableMap(copy);
    }

    private static void validateMetadataKey(String key) {
        String trimmed = key.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "metadata keys must contain between 1 and "
                            + MAX_KEY_LENGTH + " characters"
            );
        }
        String normalized = trimmed.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]", "");
        if (ALLOWED_TOKEN_KEYS.contains(normalized)
                || ALLOWED_CREDENTIAL_KEYS.contains(normalized)) {
            return;
        }
        for (String forbidden : FORBIDDEN_KEY_SUBSTRINGS) {
            if (normalized.contains(forbidden)) {
                throw new IllegalArgumentException(
                        "metadata key is not allowed: " + trimmed
                );
            }
        }
        if (normalized.endsWith("token")) {
            throw new IllegalArgumentException(
                    "metadata key is not allowed: " + trimmed
            );
        }
        if (normalized.contains("credential")) {
            throw new IllegalArgumentException(
                    "metadata key is not allowed: " + trimmed
            );
        }
    }

    private static Object immutableValue(Object value, int depth) {
        if (depth > MAX_METADATA_DEPTH) {
            throw new IllegalArgumentException(
                    "audit metadata is nested too deeply"
            );
        }
        if (value == null) {
            return null;
        }
        if (value instanceof String stringValue) {
            if (stringValue.length() > MAX_STRING_VALUE_LENGTH) {
                throw new IllegalArgumentException(
                        "metadata string values must not exceed "
                                + MAX_STRING_VALUE_LENGTH + " characters"
                );
            }
            return stringValue;
        }
        if (value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long
                || value instanceof Boolean) {
            return value;
        }
        if (value instanceof BigInteger || value instanceof BigDecimal) {
            return value;
        }
        if (value instanceof Float floatValue) {
            if (floatValue.isNaN() || floatValue.isInfinite()) {
                throw new IllegalArgumentException(
                        "audit metadata numbers must be finite"
                );
            }
            return value;
        }
        if (value instanceof Double doubleValue) {
            if (doubleValue.isNaN() || doubleValue.isInfinite()) {
                throw new IllegalArgumentException(
                        "audit metadata numbers must be finite"
                );
            }
            return value;
        }

        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> {
                if (!(key instanceof String stringKey)) {
                    throw new IllegalArgumentException(
                            "metadata object keys must be strings"
                    );
                }
                validateMetadataKey(stringKey);
                nested.put(
                        stringKey,
                        immutableValue(nestedValue, depth + 1)
                );
            });
            return Collections.unmodifiableMap(nested);
        }

        if (value instanceof List<?> list) {
            return Collections.unmodifiableList(
                    list.stream()
                            .map(item -> immutableValue(item, depth + 1))
                            .toList()
            );
        }

        throw new IllegalArgumentException(
                "Unsupported audit metadata value type: "
                        + value.getClass().getName()
        );
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (outcome == null) {
            outcome = SUCCESS;
        }
        if (actorType == null) {
            actorType = ACTOR_USER;
        }
    }

    private static String requireText(
            String value,
            int maxLength,
            String field
    ) {
        Objects.requireNonNull(value, field + " cannot be null");
        String normalized = value.trim();

        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(
                    field + " must contain between 1 and "
                            + maxLength + " characters"
            );
        }

        return normalized;
    }

    private static String optionalText(
            String value,
            int maxLength,
            String field
    ) {
        if (value == null) {
            return null;
        }

        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(
                    field + " must contain at most "
                            + maxLength + " characters"
            );
        }

        return normalized;
    }

    public UUID getId() {
        return id;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public String getActorType() {
        return actorType;
    }

    public UUID getAgentRunId() {
        return agentRunId;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getAction() {
        return action;
    }

    public String getResourceType() {
        return resourceType;
    }

    public String getResourceId() {
        return resourceId;
    }

    public String getOutcome() {
        return outcome;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public Map<String, Object> getMetadata() {
        return immutableMap(metadata);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
