package com.affiliateos.backend.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "email_verification_tokens")
public class EmailVerificationToken {

    private static final Pattern SHA256_HEX =
            Pattern.compile("^[0-9a-f]{64}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserAccount user;

    @Column(
            name = "token_hash",
            nullable = false,
            unique = true,
            length = 64,
            columnDefinition = "char(64)"
    )
    private String tokenHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected EmailVerificationToken() {
    }

    public EmailVerificationToken(
            UserAccount user,
            String tokenHash,
            Instant expiresAt
    ) {
        this.user = Objects.requireNonNull(
                user,
                "User cannot be null"
        );

        this.tokenHash = requireValidHash(tokenHash);

        this.createdAt = Instant.now();

        this.expiresAt = Objects.requireNonNull(
                expiresAt,
                "Expiry cannot be null"
        );

        if (!this.expiresAt.isAfter(this.createdAt)) {
            throw new IllegalArgumentException(
                    "Token expiry must be after creation time"
            );
        }
    }

    private static String requireValidHash(String tokenHash) {
        Objects.requireNonNull(
                tokenHash,
                "Token hash cannot be null"
        );

        if (!SHA256_HEX.matcher(tokenHash).matches()) {
            throw new IllegalArgumentException(
                    "Token hash must be 64 lowercase hexadecimal characters"
            );
        }

        return tokenHash;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public boolean isUsableAt(Instant now) {
        Objects.requireNonNull(now, "Current time cannot be null");

        return consumedAt == null
                && revokedAt == null
                && expiresAt.isAfter(now);
    }

    public void consume(Instant now) {
        Objects.requireNonNull(now, "Consumption time cannot be null");

        if (!isUsableAt(now)) {
            throw new IllegalStateException(
                    "Verification token is expired, consumed, or revoked"
            );
        }

        consumedAt = now;
    }

    public void revoke(Instant now) {
        Objects.requireNonNull(now, "Revocation time cannot be null");

        if (consumedAt != null) {
            throw new IllegalStateException(
                    "A consumed verification token cannot be revoked"
            );
        }

        if (revokedAt == null) {
            revokedAt = now;
        }
    }

    public UUID getId() {
        return id;
    }

    public UserAccount getUser() {
        return user;
    }

    public String getTokenHash() {
        return tokenHash;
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
}
