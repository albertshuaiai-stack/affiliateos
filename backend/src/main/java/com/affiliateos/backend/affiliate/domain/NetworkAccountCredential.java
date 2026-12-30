package com.affiliateos.backend.affiliate.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "network_account_credentials")
public class NetworkAccountCredential {

    @Id
    @Column(name = "account_id")
    private UUID accountId;

    @Column(name = "credential_version", nullable = false)
    private int credentialVersion = 1;

    @Column(name = "credential_schema_version", nullable = false)
    private int credentialSchemaVersion = 1;

    @Column(name = "payload_ciphertext", nullable = false)
    private byte[] payloadCiphertext;

    @Column(name = "payload_nonce", nullable = false)
    private byte[] payloadNonce;

    @Column(name = "key_version", nullable = false, length = 50)
    private String keyVersion;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected NetworkAccountCredential() {
    }

    public static NetworkAccountCredential create(
            UUID accountId,
            byte[] payloadCiphertext,
            byte[] payloadNonce,
            String keyVersion,
            int credentialSchemaVersion,
            UUID updatedBy
    ) {
        NetworkAccountCredential credential = new NetworkAccountCredential();
        credential.accountId = Objects.requireNonNull(accountId, "accountId cannot be null");
        Objects.requireNonNull(payloadCiphertext, "payloadCiphertext cannot be null");
        if (payloadCiphertext.length == 0) {
            throw new IllegalArgumentException("payloadCiphertext cannot be empty");
        }
        Objects.requireNonNull(payloadNonce, "payloadNonce cannot be null");
        if (payloadNonce.length != 12) {
            throw new IllegalArgumentException("payloadNonce must be exactly 12 bytes");
        }
        credential.payloadCiphertext = payloadCiphertext.clone();
        credential.payloadNonce = payloadNonce.clone();
        credential.keyVersion = AffiliateNetwork.requireMaxLength(
                AffiliateNetwork.requireText(keyVersion, "keyVersion").trim(), 50, "keyVersion");
        if (credentialSchemaVersion < 1) {
            throw new IllegalArgumentException("credentialSchemaVersion must be >= 1");
        }
        credential.credentialSchemaVersion = credentialSchemaVersion;
        credential.credentialVersion = 1;
        credential.updatedBy = updatedBy;
        return credential;
    }

    public void replacePayload(
            byte[] payloadCiphertext,
            byte[] payloadNonce,
            String keyVersion,
            int credentialSchemaVersion,
            UUID updatedBy
    ) {
        if (payloadCiphertext == null || payloadCiphertext.length == 0) {
            throw new IllegalArgumentException("payloadCiphertext cannot be empty");
        }
        if (payloadNonce == null || payloadNonce.length != 12) {
            throw new IllegalArgumentException("payloadNonce must be exactly 12 bytes");
        }
        String normalizedKeyVersion = AffiliateNetwork.requireText(keyVersion, "keyVersion").trim();
        if (normalizedKeyVersion.length() > 50) {
            throw new IllegalArgumentException("keyVersion exceeds 50 characters");
        }
        if (credentialSchemaVersion < 1) {
            throw new IllegalArgumentException("credentialSchemaVersion must be >= 1");
        }
        this.payloadCiphertext = payloadCiphertext.clone();
        this.payloadNonce = payloadNonce.clone();
        this.keyVersion = normalizedKeyVersion;
        this.credentialSchemaVersion = credentialSchemaVersion;
        this.credentialVersion = credentialVersion + 1;
        this.updatedBy = updatedBy;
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

    public UUID getAccountId() {
        return accountId;
    }

    public int getCredentialVersion() {
        return credentialVersion;
    }

    public int getCredentialSchemaVersion() {
        return credentialSchemaVersion;
    }

    public byte[] getPayloadCiphertext() {
        return payloadCiphertext.clone();
    }

    public byte[] getPayloadNonce() {
        return payloadNonce.clone();
    }

    public String getKeyVersion() {
        return keyVersion;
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
