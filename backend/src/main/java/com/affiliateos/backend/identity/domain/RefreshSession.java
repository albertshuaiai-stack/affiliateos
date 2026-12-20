
package com.affiliateos.backend.identity.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "refresh_sessions")
public class RefreshSession {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserAccount user;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 128)
    private String tokenHash;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_session_id")
    private RefreshSession parentSession;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replaced_by_session_id")
    private RefreshSession replacedBySession;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "device_name", length = 200)
    private String deviceName;

    @Column(name = "user_agent", length = 1024)
    private String userAgent;

    protected RefreshSession() {
    }

    public RefreshSession(
            UserAccount user,
            UUID familyId,
            String tokenHash,
            Instant expiresAt,
            RefreshSession parentSession,
            String deviceName,
            String userAgent
    ) {
        this.user = Objects.requireNonNull(user, "User cannot be null");
        this.familyId = Objects.requireNonNull(familyId, "Family ID cannot be null");
        this.tokenHash = requireText(tokenHash, "Token hash");
        this.expiresAt = Objects.requireNonNull(expiresAt, "Expiry cannot be null");

        if (!expiresAt.isAfter(Instant.now())) {
            throw new IllegalArgumentException("Expiry must be in the future");
        }

        this.parentSession = parentSession;
        this.deviceName = deviceName;
        this.userAgent = userAgent;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field + " cannot be null");

        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " cannot be blank");
        }

        return value;
    }

    public void consumeAndReplace(RefreshSession replacement) {
        if (consumedAt != null || revokedAt != null) {
            throw new IllegalStateException("Session is already consumed or revoked");
        }

        this.consumedAt = Instant.now();
        this.replacedBySession = Objects.requireNonNull(
                replacement,
                "Replacement session cannot be null"
        );
    }

    public void revoke() {
        if (revokedAt == null) {
            revokedAt = Instant.now();
        }
    }

    public boolean isExpired() {
        return !expiresAt.isAfter(Instant.now());
    }

    public boolean isActive() {
        return consumedAt == null
                && revokedAt == null
                && !isExpired();
    }

    public UUID getId() {
        return id;
    }

    public UserAccount getUser() {
        return user;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public RefreshSession getParentSession() {
        return parentSession;
    }

    public RefreshSession getReplacedBySession() {
        return replacedBySession;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getConsumedAt() {
        return consumedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public String getUserAgent() {
        return userAgent;
    }
}
