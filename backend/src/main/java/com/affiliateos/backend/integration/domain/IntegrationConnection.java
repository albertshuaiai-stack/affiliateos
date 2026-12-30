package com.affiliateos.backend.integration.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * A workspace connection to one external provider account.
 *
 * <p>Status rules (4.11 design §2.4): ACTIVE &lt;-&gt; DISABLED is a manual
 * toggle; ERROR is set by the system on authentication/permanent failures and
 * is cleared by a successful test/sync or a credential update. Connections are
 * never hard-deleted.</p>
 */
@Entity
@Table(name = "integration_connections")
public class IntegrationConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "provider_id", nullable = false, updatable = false)
    private UUID providerId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "external_account_id", length = 255)
    private String externalAccountId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> config = new LinkedHashMap<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ConnectionStatus status = ConnectionStatus.ACTIVE;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_success_at")
    private Instant lastSuccessAt;

    @Column(name = "last_error_code", length = 60)
    private String lastErrorCode;

    @Column(name = "last_error_summary", length = 500)
    private String lastErrorSummary;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected IntegrationConnection() {
    }

    public IntegrationConnection(
            UUID workspaceId,
            UUID providerId,
            String name,
            String externalAccountId,
            Map<String, Object> config,
            UUID actorUserId
    ) {
        this.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.name = Objects.requireNonNull(name, "name");
        this.externalAccountId = externalAccountId;
        this.config = config == null ? new LinkedHashMap<>() : new LinkedHashMap<>(config);
        this.status = ConnectionStatus.ACTIVE;
        this.createdBy = actorUserId;
        this.updatedBy = actorUserId;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public void updateDetails(
            String name,
            String externalAccountId,
            Map<String, Object> config,
            UUID actorUserId
    ) {
        this.name = Objects.requireNonNull(name, "name");
        this.externalAccountId = externalAccountId;
        this.config = config == null ? new LinkedHashMap<>() : new LinkedHashMap<>(config);
        this.updatedBy = actorUserId;
    }

    public void disable(UUID actorUserId) {
        if (status == ConnectionStatus.DISABLED) {
            return;
        }
        this.status = ConnectionStatus.DISABLED;
        this.updatedBy = actorUserId;
    }

    public void enable(UUID actorUserId) {
        if (status == ConnectionStatus.ACTIVE) {
            return;
        }
        this.status = ConnectionStatus.ACTIVE;
        this.lastErrorCode = null;
        this.lastErrorSummary = null;
        this.updatedBy = actorUserId;
    }

    /*
     * Authentication/permanent failure observed by testConnection or sync:
     * an ERROR connection stays ERROR; DISABLED connections are not changed
     * by system failures (they do not run).
     */
    public void markSystemError(
            String errorCode,
            String errorSummary,
            UUID actorUserId
    ) {
        if (status == ConnectionStatus.DISABLED) {
            return;
        }
        this.status = ConnectionStatus.ERROR;
        this.lastErrorCode = errorCode;
        this.lastErrorSummary = errorSummary;
        this.updatedBy = actorUserId;
    }

    /*
     * Successful test/sync: ERROR recovers to ACTIVE; DISABLED stays DISABLED
     * (the manual toggle is not overridden by a system action).
     */
    public void markSystemSuccess(UUID actorUserId) {
        if (status == ConnectionStatus.ERROR) {
            this.status = ConnectionStatus.ACTIVE;
        }
        this.lastErrorCode = null;
        this.lastErrorSummary = null;
        this.updatedBy = actorUserId;
    }

    public void recordSyncAttempt(
            Instant attemptedAt,
            boolean success,
            String errorCode,
            String errorSummary,
            boolean authOrPermanentFailure,
            UUID actorUserId
    ) {
        this.lastAttemptAt = attemptedAt;
        if (success) {
            this.lastSuccessAt = attemptedAt;
            markSystemSuccess(actorUserId);
            return;
        }
        this.lastErrorCode = errorCode;
        this.lastErrorSummary = errorSummary;
        if (authOrPermanentFailure) {
            if (status != ConnectionStatus.DISABLED) {
                this.status = ConnectionStatus.ERROR;
            }
        }
        this.updatedBy = actorUserId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getProviderId() {
        return providerId;
    }

    public String getName() {
        return name;
    }

    public String getExternalAccountId() {
        return externalAccountId;
    }

    public Map<String, Object> getConfig() {
        return config == null ? Map.of() : Map.copyOf(config);
    }

    public ConnectionStatus getStatus() {
        return status;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public Instant getLastSuccessAt() {
        return lastSuccessAt;
    }

    public String getLastErrorCode() {
        return lastErrorCode;
    }

    public String getLastErrorSummary() {
        return lastErrorSummary;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public UUID getUpdatedBy() {
        return updatedBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
