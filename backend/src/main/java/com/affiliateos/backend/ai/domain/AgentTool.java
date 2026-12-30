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

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Globally registered tool (4.8 §3.3.3): schema, risk, side effect, approval
 * requirement and internal handler key. Rows are seeded by migrations only
 * (no management API in v1). handlerKey is internal and never exposed to models.
 */
@Entity
@Table(name = "agent_tools")
public class AgentTool {

    public enum RiskLevel {
        LOW, MEDIUM, HIGH
    }

    public enum SideEffect {
        READ, WRITE
    }

    public enum Status {
        ACTIVE, ARCHIVED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 100, unique = true)
    private String code;

    @Column(nullable = false, length = 160)
    private String name;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 10)
    private RiskLevel riskLevel;

    @Enumerated(EnumType.STRING)
    @Column(name = "side_effect", nullable = false, length = 10)
    private SideEffect sideEffect;

    @Column(name = "requires_approval", nullable = false)
    private boolean requiresApproval;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_schema", nullable = false)
    private Map<String, Object> inputSchema;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "output_schema")
    private Map<String, Object> outputSchema;

    @Column(name = "handler_key", nullable = false, length = 120, unique = true)
    private String handlerKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AgentTool() {
    }

    public UUID getId() {
        return id;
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

    public RiskLevel getRiskLevel() {
        return riskLevel;
    }

    public SideEffect getSideEffect() {
        return sideEffect;
    }

    public boolean isRequiresApproval() {
        return requiresApproval;
    }

    public Map<String, Object> getInputSchema() {
        return inputSchema == null ? null : new LinkedHashMap<>(inputSchema);
    }

    public Map<String, Object> getOutputSchema() {
        return outputSchema == null ? null : new LinkedHashMap<>(outputSchema);
    }

    public String getHandlerKey() {
        return handlerKey;
    }

    public Status getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
