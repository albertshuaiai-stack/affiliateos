package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Append-only model usage ledger (4.8 §3.3.10 + P1-07 cached/reasoning tokens).
 * Costs are computed by Java from model_pricing, never trusted from the service.
 */
@Entity
@Table(name = "model_usage_records")
public class ModelUsageRecord {

    public enum Status {
        SUCCESS, FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "step_id", updatable = false)
    private UUID stepId;

    @Column(nullable = false, length = 40, updatable = false)
    private String provider;

    @Column(nullable = false, length = 80, updatable = false)
    private String model;

    @Column(name = "request_id", length = 120, updatable = false)
    private String requestId;

    @Column(name = "prompt_tokens", nullable = false, updatable = false)
    private int promptTokens;

    @Column(name = "completion_tokens", nullable = false, updatable = false)
    private int completionTokens;

    @Column(name = "total_tokens", nullable = false, updatable = false)
    private int totalTokens;

    @Column(name = "cached_input_tokens", updatable = false)
    private Integer cachedInputTokens;

    @Column(name = "reasoning_tokens", updatable = false)
    private Integer reasoningTokens;

    @Column(name = "cost_amount", nullable = false, updatable = false)
    private BigDecimal costAmount = BigDecimal.ZERO;

    @Column(name = "cost_currency", nullable = false, length = 3, updatable = false)
    private String costCurrency;

    @Column(name = "pricing_version", nullable = false, length = 40, updatable = false)
    private String pricingVersion;

    @Column(name = "latency_ms", updatable = false)
    private Integer latencyMs;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private Status status;

    @Column(name = "error_code", length = 60, updatable = false)
    private String errorCode;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ModelUsageRecord() {
    }

    /** Creation data for one model call. */
    public record NewUsage(
            UUID workspaceId,
            UUID taskId,
            UUID runId,
            UUID stepId,
            String provider,
            String model,
            String requestId,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            Integer cachedInputTokens,
            Integer reasoningTokens,
            BigDecimal costAmount,
            String costCurrency,
            String pricingVersion,
            Integer latencyMs,
            Status status,
            String errorCode,
            Instant occurredAt
    ) {
    }

    public static ModelUsageRecord create(NewUsage usage, Instant now) {
        if (usage.promptTokens() < 0 || usage.completionTokens() < 0 || usage.totalTokens() < 0
                || (usage.cachedInputTokens() != null && usage.cachedInputTokens() < 0)
                || (usage.reasoningTokens() != null && usage.reasoningTokens() < 0)
                || (usage.latencyMs() != null && usage.latencyMs() < 0)) {
            throw new IllegalArgumentException("token/latency counts cannot be negative");
        }
        if (usage.costAmount() == null || usage.costAmount().signum() < 0) {
            throw new IllegalArgumentException("costAmount cannot be negative");
        }
        if (usage.costCurrency() == null || !usage.costCurrency().matches("^[A-Z]{3}$")) {
            throw new IllegalArgumentException("costCurrency must be an ISO-4217 code");
        }
        ModelUsageRecord record = new ModelUsageRecord();
        record.workspaceId = DomainChecks.requireId(usage.workspaceId(), "workspaceId");
        record.taskId = DomainChecks.requireId(usage.taskId(), "taskId");
        record.runId = DomainChecks.requireId(usage.runId(), "runId");
        record.stepId = usage.stepId();
        record.provider = DomainChecks.requireText(usage.provider(), 40, "provider");
        record.model = DomainChecks.requireText(usage.model(), 80, "model");
        record.requestId = DomainChecks.optionalText(usage.requestId(), 120, "requestId");
        record.promptTokens = usage.promptTokens();
        record.completionTokens = usage.completionTokens();
        record.totalTokens = usage.totalTokens();
        record.cachedInputTokens = usage.cachedInputTokens();
        record.reasoningTokens = usage.reasoningTokens();
        record.costAmount = usage.costAmount();
        record.costCurrency = usage.costCurrency();
        record.pricingVersion = DomainChecks.requireText(usage.pricingVersion(), 40, "pricingVersion");
        record.latencyMs = usage.latencyMs();
        record.status = usage.status() == null ? Status.SUCCESS : usage.status();
        record.errorCode = DomainChecks.optionalText(usage.errorCode(), 60, "errorCode");
        record.occurredAt = java.util.Objects.requireNonNull(usage.occurredAt(), "occurredAt cannot be null");
        record.createdAt = now;
        return record;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getTaskId() {
        return taskId;
    }

    public UUID getRunId() {
        return runId;
    }

    public UUID getStepId() {
        return stepId;
    }

    public String getProvider() {
        return provider;
    }

    public String getModel() {
        return model;
    }

    public String getRequestId() {
        return requestId;
    }

    public int getPromptTokens() {
        return promptTokens;
    }

    public int getCompletionTokens() {
        return completionTokens;
    }

    public int getTotalTokens() {
        return totalTokens;
    }

    public Integer getCachedInputTokens() {
        return cachedInputTokens;
    }

    public Integer getReasoningTokens() {
        return reasoningTokens;
    }

    public BigDecimal getCostAmount() {
        return costAmount;
    }

    public String getCostCurrency() {
        return costCurrency;
    }

    public String getPricingVersion() {
        return pricingVersion;
    }

    public Integer getLatencyMs() {
        return latencyMs;
    }

    public Status getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
