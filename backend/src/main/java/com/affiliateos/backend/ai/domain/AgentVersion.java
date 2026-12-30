package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Immutable agent version (4.8 §3.3.2): DRAFT -> PUBLISHED -> ARCHIVED. */
@Entity
@Table(name = "agent_versions")
public class AgentVersion {

    public enum Status {
        DRAFT, PUBLISHED, ARCHIVED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "agent_id", nullable = false, updatable = false)
    private UUID agentId;

    @Column(nullable = false, updatable = false)
    private int version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;

    @Column(name = "prompt_version_id", nullable = false, updatable = false)
    private UUID promptVersionId;

    @Column(nullable = false, length = 80, updatable = false)
    private String model;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "model_params", nullable = false)
    private Map<String, Object> modelParams = new LinkedHashMap<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_schema")
    private Map<String, Object> inputSchema;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "output_schema", nullable = false)
    private Map<String, Object> outputSchema;

    @Column(name = "timeout_seconds", nullable = false)
    private int timeoutSeconds = 600;

    @Column(name = "max_tokens")
    private Long maxTokens;

    @Column(name = "max_cost")
    private BigDecimal maxCost;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_by")
    private UUID publishedBy;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AgentVersion() {
    }

    public static AgentVersion createDraft(
            UUID workspaceId,
            UUID agentId,
            int version,
            UUID promptVersionId,
            String model,
            Map<String, Object> modelParams,
            Map<String, Object> inputSchema,
            Map<String, Object> outputSchema,
            int timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            UUID createdBy,
            Instant now
    ) {
        AgentVersion entity = new AgentVersion();
        entity.workspaceId = DomainChecks.requireId(workspaceId, "workspaceId");
        entity.agentId = DomainChecks.requireId(agentId, "agentId");
        if (version < 1) {
            throw new IllegalArgumentException("version must be >= 1");
        }
        entity.version = version;
        entity.status = Status.DRAFT;
        entity.promptVersionId = DomainChecks.requireId(promptVersionId, "promptVersionId");
        entity.model = DomainChecks.requireText(model, 80, "model");
        entity.modelParams = modelParams == null ? new LinkedHashMap<>() : new LinkedHashMap<>(modelParams);
        entity.inputSchema = inputSchema == null ? null : new LinkedHashMap<>(inputSchema);
        if (outputSchema == null) {
            throw new IllegalArgumentException("outputSchema cannot be null");
        }
        entity.outputSchema = new LinkedHashMap<>(outputSchema);
        entity.timeoutSeconds = DomainChecks.requireRange(timeoutSeconds, 30, 3600, "timeoutSeconds");
        if (maxTokens != null && maxTokens <= 0) {
            throw new IllegalArgumentException("maxTokens must be > 0");
        }
        entity.maxTokens = maxTokens;
        entity.maxCost = DomainChecks.requireNonNegative(maxCost, "maxCost");
        entity.createdBy = DomainChecks.requireId(createdBy, "createdBy");
        entity.createdAt = now;
        return entity;
    }

    public void publish(UUID publishedBy, Instant now) {
        if (status != Status.DRAFT) {
            throw new IllegalStateException("Only a DRAFT agent version can be published");
        }
        this.status = Status.PUBLISHED;
        this.publishedAt = now;
        this.publishedBy = DomainChecks.requireId(publishedBy, "publishedBy");
    }

    public void archive(Instant now) {
        if (status != Status.PUBLISHED) {
            throw new IllegalStateException("Only a PUBLISHED agent version can be archived");
        }
        this.status = Status.ARCHIVED;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public int getVersion() {
        return version;
    }

    public Status getStatus() {
        return status;
    }

    public UUID getPromptVersionId() {
        return promptVersionId;
    }

    public String getModel() {
        return model;
    }

    public Map<String, Object> getModelParams() {
        return modelParams == null ? null : new LinkedHashMap<>(modelParams);
    }

    public Map<String, Object> getInputSchema() {
        return inputSchema == null ? null : new LinkedHashMap<>(inputSchema);
    }

    public Map<String, Object> getOutputSchema() {
        return outputSchema == null ? null : new LinkedHashMap<>(outputSchema);
    }

    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public Long getMaxTokens() {
        return maxTokens;
    }

    public BigDecimal getMaxCost() {
        return maxCost;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public UUID getPublishedBy() {
        return publishedBy;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
