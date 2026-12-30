package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.io.Serializable;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Version-level tool whitelist (4.8 §3.3.4). */
@Entity
@Table(name = "agent_version_tools")
@IdClass(AgentVersionTool.Key.class)
public class AgentVersionTool {

    @Id
    @Column(name = "agent_version_id", nullable = false, updatable = false)
    private UUID agentVersionId;

    @Id
    @Column(name = "tool_id", nullable = false, updatable = false)
    private UUID toolId;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> config = new LinkedHashMap<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AgentVersionTool() {
    }

    public static AgentVersionTool create(
            UUID agentVersionId,
            UUID toolId,
            UUID workspaceId,
            Map<String, Object> config,
            Instant now
    ) {
        AgentVersionTool entity = new AgentVersionTool();
        entity.agentVersionId = DomainChecks.requireId(agentVersionId, "agentVersionId");
        entity.toolId = DomainChecks.requireId(toolId, "toolId");
        entity.workspaceId = DomainChecks.requireId(workspaceId, "workspaceId");
        entity.config = config == null ? new LinkedHashMap<>() : new LinkedHashMap<>(config);
        entity.createdAt = now;
        return entity;
    }

    public UUID getAgentVersionId() {
        return agentVersionId;
    }

    public UUID getToolId() {
        return toolId;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public Map<String, Object> getConfig() {
        return config == null ? null : new LinkedHashMap<>(config);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** Composite primary key (named Key so it does not shadow the jakarta.persistence.Id annotation). */
    public static class Key implements Serializable {

        private UUID agentVersionId;
        private UUID toolId;

        public Key() {
        }

        public Key(UUID agentVersionId, UUID toolId) {
            this.agentVersionId = agentVersionId;
            this.toolId = toolId;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key key)) {
                return false;
            }
            return Objects.equals(agentVersionId, key.agentVersionId) && Objects.equals(toolId, key.toolId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(agentVersionId, toolId);
        }
    }
}
