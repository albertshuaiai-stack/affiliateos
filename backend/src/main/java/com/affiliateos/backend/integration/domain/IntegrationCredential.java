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

import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/**
 * Encrypted credential version of a connection. Only ciphertext, nonce and key
 * version are stored; plaintext never leaves the application. Exactly one
 * ACTIVE row per (connection, credential_kind) is enforced by the database.
 */
@Entity
@Table(name = "integration_credentials")
public class IntegrationCredential {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "connection_id", nullable = false, updatable = false)
    private UUID connectionId;

    @Column(name = "credential_kind", nullable = false, updatable = false, length = 40)
    private String credentialKind;

    @Column(name = "credential_schema_version", nullable = false, updatable = false)
    private int credentialSchemaVersion = 1;

    @Column(name = "payload_ciphertext", nullable = false, updatable = false)
    private byte[] payloadCiphertext;

    @Column(name = "payload_nonce", nullable = false, updatable = false)
    private byte[] payloadNonce;

    @Column(name = "key_version", nullable = false, updatable = false, length = 50)
    private String keyVersion;

    @Column(nullable = false, updatable = false)
    private int version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CredentialStatus status = CredentialStatus.ACTIVE;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "last_refreshed_at")
    private Instant lastRefreshedAt;

    @Column(name = "last_rotated_at")
    private Instant lastRotatedAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected IntegrationCredential() {
    }

    public IntegrationCredential(
            UUID workspaceId,
            UUID connectionId,
            String credentialKind,
            int credentialSchemaVersion,
            byte[] payloadCiphertext,
            byte[] payloadNonce,
            String keyVersion,
            int version,
            Instant expiresAt,
            UUID actorUserId
    ) {
        this.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        this.connectionId = Objects.requireNonNull(connectionId, "connectionId");
        this.credentialKind = Objects.requireNonNull(credentialKind, "credentialKind");
        this.credentialSchemaVersion = credentialSchemaVersion;
        this.payloadCiphertext = Objects.requireNonNull(payloadCiphertext, "payloadCiphertext");
        this.payloadNonce = Objects.requireNonNull(payloadNonce, "payloadNonce");
        this.keyVersion = Objects.requireNonNull(keyVersion, "keyVersion");
        this.version = version;
        this.status = CredentialStatus.ACTIVE;
        this.expiresAt = expiresAt;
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

    public void revoke(UUID actorUserId) {
        if (status == CredentialStatus.REVOKED) {
            return;
        }
        this.status = CredentialStatus.REVOKED;
        this.updatedBy = actorUserId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getConnectionId() {
        return connectionId;
    }

    public String getCredentialKind() {
        return credentialKind;
    }

    public int getCredentialSchemaVersion() {
        return credentialSchemaVersion;
    }

    public byte[] getPayloadCiphertext() {
        return payloadCiphertext == null ? null : Arrays.copyOf(payloadCiphertext, payloadCiphertext.length);
    }

    public byte[] getPayloadNonce() {
        return payloadNonce == null ? null : Arrays.copyOf(payloadNonce, payloadNonce.length);
    }

    public String getKeyVersion() {
        return keyVersion;
    }

    public int getVersion() {
        return version;
    }

    public CredentialStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getLastRefreshedAt() {
        return lastRefreshedAt;
    }

    public Instant getLastRotatedAt() {
        return lastRotatedAt;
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
