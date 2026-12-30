package com.affiliateos.backend.integration.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Global provider catalog entry (no workspace_id). Rows are created by
 * migrations/ops only; there is no user write API (4.11 design §1.1/§3.3).
 */
@Entity
@Table(name = "integration_providers")
public class IntegrationProvider {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 60)
    private String code;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(nullable = false, length = 20)
    private String kind;

    @Column(nullable = false, length = 20)
    private String status = "ACTIVE";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "auth_types", nullable = false)
    private List<String> authTypes = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> capabilities = new LinkedHashMap<>();

    @Column(name = "rate_limit_per_minute")
    private Integer rateLimitPerMinute;

    @Column(name = "rate_limit_per_day")
    private Integer rateLimitPerDay;

    @Column(name = "max_retry_attempts", nullable = false)
    private int maxRetryAttempts = 3;

    @Column(name = "base_backoff_seconds", nullable = false)
    private int baseBackoffSeconds = 1;

    @Column(name = "max_backoff_seconds", nullable = false)
    private int maxBackoffSeconds = 60;

    @Column(name = "connect_timeout_ms", nullable = false)
    private int connectTimeoutMs = 5000;

    @Column(name = "read_timeout_ms", nullable = false)
    private int readTimeoutMs = 15000;

    @Column(name = "webhook_signature_scheme", nullable = false, length = 30)
    private String webhookSignatureScheme = "NONE";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected IntegrationProvider() {
    }

    public boolean isActive() {
        return "ACTIVE".equals(status);
    }

    public boolean capabilityEnabled(String capability) {
        Object value = capabilities == null ? null : capabilities.get(capability);
        return Boolean.TRUE.equals(value);
    }

    public boolean supportsAuthType(String authType) {
        return authTypes != null && authTypes.contains(authType);
    }

    public UUID getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getKind() {
        return kind;
    }

    public String getStatus() {
        return status;
    }

    public List<String> getAuthTypes() {
        return authTypes == null ? List.of() : List.copyOf(authTypes);
    }

    public Map<String, Object> getCapabilities() {
        return capabilities == null ? Map.of() : Map.copyOf(capabilities);
    }

    public Integer getRateLimitPerMinute() {
        return rateLimitPerMinute;
    }

    public Integer getRateLimitPerDay() {
        return rateLimitPerDay;
    }

    public int getMaxRetryAttempts() {
        return maxRetryAttempts;
    }

    public int getBaseBackoffSeconds() {
        return baseBackoffSeconds;
    }

    public int getMaxBackoffSeconds() {
        return maxBackoffSeconds;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public String getWebhookSignatureScheme() {
        return webhookSignatureScheme;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
