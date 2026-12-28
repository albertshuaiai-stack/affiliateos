package com.affiliateos.backend.audit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "audit_logs")
public class AuditLog {

    private static final String SUCCESS = "SUCCESS";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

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
            Map<String, Object> metadata
    ) {
        this.actorUserId = actorUserId;
        this.workspaceId = workspaceId;
        this.action = requireText(action, 120, "action");
        this.resourceType = optionalText(resourceType, 100, "resourceType");
        this.resourceId = optionalText(resourceId, 128, "resourceId");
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
        return new AuditLog(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata
        );
    }

    private static Map<String, Object> immutableMap(
            Map<String, Object> source
    ) {
        Objects.requireNonNull(source, "metadata cannot be null");

        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            Objects.requireNonNull(key, "metadata keys cannot be null");
            copy.put(key, immutableValue(value));
        });

        return Collections.unmodifiableMap(copy);
    }

    private static Object immutableValue(Object value) {
        if (value == null
                || value instanceof String
                || value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long
                || value instanceof Float
                || value instanceof Double
                || value instanceof BigInteger
                || value instanceof BigDecimal
                || value instanceof Boolean) {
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
                nested.put(stringKey, immutableValue(nestedValue));
            });
            return Collections.unmodifiableMap(nested);
        }

        if (value instanceof List<?> list) {
            return Collections.unmodifiableList(
                    list.stream()
                            .map(AuditLog::immutableValue)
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
        outcome = SUCCESS;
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

    public Map<String, Object> getMetadata() {
        return immutableMap(metadata);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
