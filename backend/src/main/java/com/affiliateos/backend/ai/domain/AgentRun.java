package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** One attempt of an agent task (4.8 §3.3.7). Retry = new run with attempt+1. */
@Entity
@Table(name = "agent_runs")
public class AgentRun {

    public enum Status {
        RUNNING, SUCCEEDED, FAILED, CANCELLED, TIMED_OUT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(nullable = false, updatable = false)
    private int attempt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.RUNNING;

    @Column(name = "agent_version_id", nullable = false, updatable = false)
    private UUID agentVersionId;

    @Column(name = "prompt_version_id", nullable = false, updatable = false)
    private UUID promptVersionId;

    @Column(nullable = false, length = 80, updatable = false)
    private String model;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> result;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "tokens_input", nullable = false)
    private int tokensInput;

    @Column(name = "tokens_output", nullable = false)
    private int tokensOutput;

    @Column(name = "tokens_total", nullable = false)
    private int tokensTotal;

    @Column(name = "cost_amount", nullable = false)
    private BigDecimal costAmount = BigDecimal.ZERO;

    @Column(name = "cost_currency", nullable = false, length = 3)
    private String costCurrency;

    @Column(name = "tool_call_count", nullable = false)
    private int toolCallCount;

    @Column(name = "approval_count", nullable = false)
    private int approvalCount;

    @Column(name = "decision_count", nullable = false)
    private int decisionCount;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "heartbeat_at")
    private Instant heartbeatAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AgentRun() {
    }

    public static AgentRun start(
            UUID workspaceId,
            UUID taskId,
            int attempt,
            UUID agentVersionId,
            UUID promptVersionId,
            String model,
            String costCurrency,
            Instant now
    ) {
        if (attempt < 1) {
            throw new IllegalArgumentException("attempt must be >= 1");
        }
        if (costCurrency == null || !costCurrency.matches("^[A-Z]{3}$")) {
            throw new IllegalArgumentException("costCurrency must be an ISO-4217 code");
        }
        AgentRun run = new AgentRun();
        run.workspaceId = DomainChecks.requireId(workspaceId, "workspaceId");
        run.taskId = DomainChecks.requireId(taskId, "taskId");
        run.attempt = attempt;
        run.status = Status.RUNNING;
        run.agentVersionId = DomainChecks.requireId(agentVersionId, "agentVersionId");
        run.promptVersionId = DomainChecks.requireId(promptVersionId, "promptVersionId");
        run.model = DomainChecks.requireText(model, 80, "model");
        run.costCurrency = costCurrency;
        run.startedAt = now;
        run.createdAt = now;
        run.updatedAt = now;
        return run;
    }

    public void succeed(Map<String, Object> result, Instant now) {
        requireRunning("succeed");
        this.result = result == null ? null : new LinkedHashMap<>(result);
        this.status = Status.SUCCEEDED;
        this.finishedAt = now;
        this.updatedAt = now;
    }

    public void fail(String errorCode, String errorMessage, Instant now) {
        requireRunning("fail");
        this.errorCode = DomainChecks.optionalText(errorCode, 60, "errorCode");
        this.errorMessage = DomainChecks.optionalText(errorMessage, 500, "errorMessage");
        this.status = Status.FAILED;
        this.finishedAt = now;
        this.updatedAt = now;
    }

    public void cancel(Instant now) {
        requireRunning("be cancelled");
        this.status = Status.CANCELLED;
        this.finishedAt = now;
        this.updatedAt = now;
    }

    public void timeOut(Instant now) {
        requireRunning("time out");
        this.status = Status.TIMED_OUT;
        this.errorCode = "TIMEOUT";
        this.finishedAt = now;
        this.updatedAt = now;
    }

    /** Aggregate all reported model-call usage into the run snapshot (tokens/cost/counts). */
    public void recordUsage(
            int tokensIn,
            int tokensOut,
            BigDecimal cost,
            String currency,
            int toolCalls,
            int approvals,
            int decisions,
            Instant now
    ) {
        if (tokensIn < 0 || tokensOut < 0 || cost == null || cost.signum() < 0
                || toolCalls < 0 || approvals < 0 || decisions < 0) {
            throw new IllegalArgumentException("usage aggregates cannot be negative");
        }
        if (currency == null || !currency.equals(this.costCurrency)) {
            throw new IllegalArgumentException("usage currency must match the run currency");
        }
        this.tokensInput = tokensIn;
        this.tokensOutput = tokensOut;
        this.tokensTotal = tokensIn + tokensOut;
        this.costAmount = cost;
        this.toolCallCount = toolCalls;
        this.approvalCount = approvals;
        this.decisionCount = decisions;
        this.updatedAt = now;
    }

    /** Count a tool call executed through the 4.8.4 gateway (read + prepare + write). */
    public void recordToolCall(Instant now) {
        requireRunning("record a tool call");
        this.toolCallCount += 1;
        this.updatedAt = now;
    }

    /** Count an approval requested by a run tool call (4.8.4 gateway). */
    public void recordApproval(Instant now) {
        requireRunning("record an approval");
        this.approvalCount += 1;
        this.updatedAt = now;
    }

    /** Count a Decision created from a callback proposal (4.8.7). */
    public void recordDecision(Instant now) {
        requireRunning("record a decision");
        this.decisionCount += 1;
        this.updatedAt = now;
    }

    /**
     * 4.8.5 callback usage aggregate: tokens and cost only. The tool/approval/decision
     * counters are owned by the tool gateway and must never be reset by a callback.
     * Unpriced model calls are recorded with cost 0 ("UNPRICED" on the usage rows), so
     * the aggregate cost stays 0 until model_pricing is seeded.
     */
    public void applyUsage(int tokensIn, int tokensOut, BigDecimal cost, String currency, Instant now) {
        requireRunning("record usage");
        if (tokensIn < 0 || tokensOut < 0 || cost == null || cost.signum() < 0) {
            throw new IllegalArgumentException("usage aggregates cannot be negative");
        }
        if (currency == null || !currency.equals(this.costCurrency)) {
            throw new IllegalArgumentException("usage currency must match the run currency");
        }
        this.tokensInput = tokensIn;
        this.tokensOutput = tokensOut;
        this.tokensTotal = tokensIn + tokensOut;
        this.costAmount = cost;
        this.updatedAt = now;
    }

    public void heartbeat(Instant now) {
        requireRunning("heartbeat");
        this.heartbeatAt = now;
        this.updatedAt = now;
    }

    private void requireRunning(String action) {
        if (status != Status.RUNNING) {
            throw new IllegalStateException("Run cannot " + action + " in status " + status);
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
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

    public int getAttempt() {
        return attempt;
    }

    public Status getStatus() {
        return status;
    }

    public UUID getAgentVersionId() {
        return agentVersionId;
    }

    public UUID getPromptVersionId() {
        return promptVersionId;
    }

    public String getModel() {
        return model;
    }

    public Map<String, Object> getResult() {
        return result == null ? null : new LinkedHashMap<>(result);
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public int getTokensInput() {
        return tokensInput;
    }

    public int getTokensOutput() {
        return tokensOutput;
    }

    public int getTokensTotal() {
        return tokensTotal;
    }

    public BigDecimal getCostAmount() {
        return costAmount;
    }

    public String getCostCurrency() {
        return costCurrency;
    }

    public int getToolCallCount() {
        return toolCallCount;
    }

    public int getApprovalCount() {
        return approvalCount;
    }

    public int getDecisionCount() {
        return decisionCount;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getHeartbeatAt() {
        return heartbeatAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
