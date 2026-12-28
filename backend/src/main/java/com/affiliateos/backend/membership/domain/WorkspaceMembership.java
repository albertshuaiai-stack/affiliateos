package com.affiliateos.backend.membership.domain;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.workspace.domain.Workspace;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "workspace_memberships")
public class WorkspaceMembership {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "workspace_id", nullable = false)
    private Workspace workspace;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserAccount user;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "membership_roles",
        joinColumns = @JoinColumn(name = "membership_id"),
        inverseJoinColumns = @JoinColumn(name = "role_id")
    )
    private Set<Role> roles = new HashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MembershipStatus status = MembershipStatus.ACTIVE;

    @Column(name = "joined_at")
    private Instant joinedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WorkspaceMembership() {
    }

    public WorkspaceMembership(Workspace workspace, UserAccount user) {
        this(workspace, user, MembershipStatus.ACTIVE, Instant.now());
    }

    private WorkspaceMembership(
            Workspace workspace,
            UserAccount user,
            MembershipStatus status,
            Instant joinedAt
    ) {
        this.workspace = Objects.requireNonNull(workspace);
        this.user = Objects.requireNonNull(user);
        this.status = Objects.requireNonNull(status);
        this.joinedAt = joinedAt;
    }

    public static WorkspaceMembership invited(
            Workspace workspace,
            UserAccount user
    ) {
        return new WorkspaceMembership(
                workspace,
                user,
                MembershipStatus.INVITED,
                null
        );
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();

        if (createdAt == null) {
            createdAt = now;
        }

        updatedAt = now;

        if (status == null) {
            status = MembershipStatus.ACTIVE;
        }

        if (status == MembershipStatus.ACTIVE && joinedAt == null) {
            joinedAt = now;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public void assignRole(Role role) {
        requireStatus(MembershipStatus.ACTIVE, "assign roles");
        this.roles.add(Objects.requireNonNull(role));
    }

    /*
     * Replaces the entire role set of an ACTIVE membership. All validation
     * happens before any mutation, so a rejected call leaves the roles
     * untouched. Callers are responsible for ensuring that at least one
     * effective OWNER remains in the workspace (assertOwnerRemains).
     */
    public void replaceRoles(Set<Role> roles) {
        requireStatus(MembershipStatus.ACTIVE, "replace roles");
        Objects.requireNonNull(roles, "Roles cannot be null.");

        if (roles.isEmpty()) {
            throw new IllegalArgumentException(
                    "At least one role is required."
            );
        }

        Set<Role> newRoles = new HashSet<>();
        for (Role role : roles) {
            newRoles.add(Objects.requireNonNull(role, "Role cannot be null."));
        }

        this.roles.clear();
        this.roles.addAll(newRoles);
    }

    public Set<Role> getRoles() {
        return Collections.unmodifiableSet(roles);
    }

    public void suspend() {
        requireStatus(MembershipStatus.ACTIVE, "suspend");
        this.status = MembershipStatus.SUSPENDED;
    }

    public void reactivate() {
        requireStatus(MembershipStatus.SUSPENDED, "reactivate");
        this.status = MembershipStatus.ACTIVE;

        if (this.joinedAt == null) {
            this.joinedAt = Instant.now();
        }
    }

    public void remove() {
        if (status != MembershipStatus.ACTIVE
                && status != MembershipStatus.SUSPENDED) {
            throw new IllegalStateException(
                    "Only active or suspended memberships can be removed."
            );
        }

        this.status = MembershipStatus.REMOVED;
    }

    public void rejoin() {
        requireStatus(MembershipStatus.REMOVED, "rejoin");
        this.roles.clear();
        this.status = MembershipStatus.ACTIVE;
        this.joinedAt = Instant.now();
    }

    public void markInvitedAfterRejoin() {
        requireStatus(MembershipStatus.ACTIVE, "mark invited after rejoin");
        this.status = MembershipStatus.INVITED;
        this.joinedAt = null;
    }

    public void acceptInvitation(Instant now) {
        Objects.requireNonNull(now, "Acceptance time cannot be null");
        requireStatus(MembershipStatus.INVITED, "accept invitation");

        if (!this.roles.isEmpty()) {
            throw new IllegalStateException(
                    "Cannot accept invitation for membership with existing roles."
            );
        }

        this.status = MembershipStatus.ACTIVE;
        this.joinedAt = now;
    }

    private void requireStatus(MembershipStatus expected, String operation) {
        if (status != expected) {
            throw new IllegalStateException(
                    "Cannot " + operation + " membership with status " + status
                            + "; expected " + expected + "."
            );
        }
    }

    public UUID getId() {
        return id;
    }

    public Workspace getWorkspace() {
        return workspace;
    }

    public UserAccount getUser() {
        return user;
    }

    public MembershipStatus getStatus() {
        return status;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
