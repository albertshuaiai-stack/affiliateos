package com.affiliateos.backend.tracking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Per network-account postback token (1:1): only the SHA-256 hex hash is stored;
 * the raw token is returned once at creation/rotation. Rotation/revocation takes
 * effect immediately.
 */
@Entity
@Table(name = "network_account_webhooks")
public class NetworkAccountWebhook {

    private static final Pattern TOKEN_HASH = Pattern.compile("^[0-9a-f]{64}$");

    @Id
    @Column(name = "account_id", updatable = false)
    private UUID accountId;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "token_version", nullable = false)
    private int tokenVersion = 1;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WebhookTokenStatus status = WebhookTokenStatus.ACTIVE;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "rotated_at")
    private Instant rotatedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected NetworkAccountWebhook() {
    }

    public static NetworkAccountWebhook create(
            UUID workspaceId,
            UUID accountId,
            String tokenHash,
            UUID createdBy,
            Instant now
    ) {
        NetworkAccountWebhook webhook = new NetworkAccountWebhook();
        webhook.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        webhook.accountId = Objects.requireNonNull(accountId, "accountId cannot be null");
        webhook.tokenHash = normalizeHash(tokenHash);
        webhook.tokenVersion = 1;
        webhook.status = WebhookTokenStatus.ACTIVE;
        webhook.createdBy = createdBy;
        Instant at = now == null ? Instant.now() : now;
        webhook.createdAt = at;
        webhook.updatedAt = at;
        return webhook;
    }

    public void rotateToken(String newTokenHash, Instant now) {
        if (status != WebhookTokenStatus.ACTIVE) {
            throw new IllegalStateException("Webhook token is not active");
        }
        Instant at = now == null ? Instant.now() : now;
        this.tokenHash = normalizeHash(newTokenHash);
        this.tokenVersion = this.tokenVersion + 1;
        this.rotatedAt = at;
        this.updatedAt = at;
    }

    /**
     * Revocation keeps the token hash (audit trail, no re-activation); the
     * REVOKED status is the gate - token lookup resolves the row by hash and the
     * ingress rejects any non-ACTIVE row with a generic 401.
     */
    public void revoke(Instant now) {
        if (status == WebhookTokenStatus.REVOKED) {
            return;
        }
        this.status = WebhookTokenStatus.REVOKED;
        this.updatedAt = now == null ? Instant.now() : now;
    }

    private static String normalizeHash(String tokenHash) {
        if (tokenHash == null || !TOKEN_HASH.matcher(tokenHash).matches()) {
            throw new IllegalArgumentException("tokenHash must be a SHA-256 hex digest");
        }
        return tokenHash;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getAccountId() {
        return accountId;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }

    public WebhookTokenStatus getStatus() {
        return status;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getRotatedAt() {
        return rotatedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
