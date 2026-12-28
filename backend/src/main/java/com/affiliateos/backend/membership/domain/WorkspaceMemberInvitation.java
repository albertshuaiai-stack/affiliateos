package com.affiliateos.backend.membership.domain;

import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.workspace.domain.Workspace;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "workspace_member_invitations")
public class WorkspaceMemberInvitation {

    private static final Pattern SHA256_HEX =
            Pattern.compile("^[0-9a-f]{64}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "workspace_id", nullable = false)
    private Workspace workspace;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invited_user_id", nullable = false)
    private UserAccount invitedUser;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invited_by")
    private UserAccount invitedBy;

    @Column(
            name = "token_hash",
            nullable = false,
            unique = true,
            length = 64,
            columnDefinition = "char(64)"
    )
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WorkspaceMemberInvitationStatus status =
            WorkspaceMemberInvitationStatus.PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WorkspaceMemberInvitation() {
    }

    public WorkspaceMemberInvitation(
            Workspace workspace,
            UserAccount invitedUser,
            UserAccount invitedBy,
            String tokenHash,
            Instant expiresAt
    ) {
        this(
                workspace,
                invitedUser,
                invitedBy,
                tokenHash,
                Instant.now(),
                expiresAt
        );
    }

    public WorkspaceMemberInvitation(
            Workspace workspace,
            UserAccount invitedUser,
            UserAccount invitedBy,
            String tokenHash,
            Instant createdAt,
            Instant expiresAt
    ) {
        this.workspace = Objects.requireNonNull(workspace);
        this.invitedUser = Objects.requireNonNull(invitedUser);
        this.invitedBy = invitedBy;
        this.tokenHash = requireValidHash(tokenHash);
        this.createdAt = Objects.requireNonNull(createdAt);
        this.expiresAt = Objects.requireNonNull(expiresAt);

        if (!this.expiresAt.isAfter(this.createdAt)) {
            throw new IllegalArgumentException(
                    "Invitation expiry must be after creation."
            );
        }

        this.status = WorkspaceMemberInvitationStatus.PENDING;
    }

    private static String requireValidHash(String tokenHash) {
        Objects.requireNonNull(tokenHash, "Token hash cannot be null");

        if (!SHA256_HEX.matcher(tokenHash).matches()) {
            throw new IllegalArgumentException(
                    "Token hash must be a lowercase SHA-256 hex string."
            );
        }

        return tokenHash;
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

    public boolean isUsableAt(Instant now) {
        Objects.requireNonNull(now);

        return status == WorkspaceMemberInvitationStatus.PENDING
                && expiresAt.isAfter(now);
    }

    public void accept(Instant now) {
        Objects.requireNonNull(now);

        if (!isUsableAt(now)) {
            throw new IllegalStateException(
                    "Invitation is not usable."
            );
        }

        this.status = WorkspaceMemberInvitationStatus.ACCEPTED;
        this.acceptedAt = now;
    }

    public void revoke(Instant now) {
        Objects.requireNonNull(now);

        if (status != WorkspaceMemberInvitationStatus.PENDING) {
            throw new IllegalStateException(
                    "Only pending invitations can be revoked."
            );
        }

        this.status = WorkspaceMemberInvitationStatus.REVOKED;
        this.revokedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public Workspace getWorkspace() {
        return workspace;
    }

    public UserAccount getInvitedUser() {
        return invitedUser;
    }

    public UserAccount getInvitedBy() {
        return invitedBy;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public WorkspaceMemberInvitationStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
