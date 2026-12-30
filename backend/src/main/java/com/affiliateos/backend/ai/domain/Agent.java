package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Workspace-level agent definition (4.8 §3.3.1). */
@Entity
@Table(name = "agents")
public class Agent {

    public enum Status {
        ACTIVE, ARCHIVED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false, length = 64, updatable = false)
    private String code;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Agent() {
    }

    public static Agent create(
            UUID workspaceId,
            String code,
            String name,
            String description,
            UUID createdBy,
            Instant now
    ) {
        Agent agent = new Agent();
        agent.workspaceId = DomainChecks.requireId(workspaceId, "workspaceId");
        agent.code = DomainChecks.requireText(code, 64, "code");
        agent.name = DomainChecks.requireText(name, 160, "name");
        agent.description = DomainChecks.optionalText(description, 2000, "description");
        agent.status = Status.ACTIVE;
        agent.createdBy = DomainChecks.requireId(createdBy, "createdBy");
        agent.createdAt = now;
        agent.updatedAt = now;
        return agent;
    }

    public void update(String name, String description, Instant now) {
        if (status == Status.ARCHIVED) {
            throw new IllegalStateException("Archived agent cannot be modified");
        }
        if (name != null) {
            this.name = DomainChecks.requireText(name, 160, "name");
        }
        if (description != null) {
            this.description = DomainChecks.optionalText(description, 2000, "description");
        }
        this.updatedAt = now;
    }

    public void archive(Instant now) {
        if (status == Status.ARCHIVED) {
            throw new IllegalStateException("Agent is already archived");
        }
        this.status = Status.ARCHIVED;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Status getStatus() {
        return status;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
