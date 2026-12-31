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
 * Append-only execution trace (4.8 §3.3.8). detail holds a redacted summary only
 * (never API keys, full prompts or raw user data).
 */
@Entity
@Table(name = "agent_run_steps")
public class AgentRunStep {

    public enum StepType {
        MODEL_CALL, TOOL_CALL, APPROVAL_WAIT, APPROVAL_DECISION, VALIDATION, ERROR
    }

    public enum Status {
        STARTED, SUCCEEDED, FAILED, DENIED, TIMED_OUT, WAITING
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

    @Column(name = "step_index", nullable = false, updatable = false)
    private int stepIndex;

    @Enumerated(EnumType.STRING)
    @Column(name = "step_type", nullable = false, length = 20, updatable = false)
    private StepType stepType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "tool_id")
    private UUID toolId;

    @Column(name = "tool_code", length = 100)
    private String toolCode;

    @Column(name = "call_id", length = 80, updatable = false)
    private String callId;

    @Column(length = 120)
    private String name;

    @Column(name = "input_digest", length = 64)
    private String inputDigest;

    @Column(name = "output_digest", length = 64)
    private String outputDigest;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> detail;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "duration_ms")
    private Integer durationMs;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    protected AgentRunStep() {
    }

    public static AgentRunStep start(
            UUID workspaceId,
            UUID taskId,
            UUID runId,
            int stepIndex,
            StepType stepType,
            UUID toolId,
            String toolCode,
            String callId,
            String name,
            Instant now
    ) {
        if (stepIndex < 1) {
            throw new IllegalArgumentException("stepIndex must be >= 1");
        }
        AgentRunStep step = new AgentRunStep();
        step.workspaceId = DomainChecks.requireId(workspaceId, "workspaceId");
        step.taskId = DomainChecks.requireId(taskId, "taskId");
        step.runId = DomainChecks.requireId(runId, "runId");
        step.stepIndex = stepIndex;
        step.stepType = stepType == null ? StepType.MODEL_CALL : stepType;
        step.status = Status.STARTED;
        step.toolId = toolId;
        step.toolCode = DomainChecks.optionalText(toolCode, 100, "toolCode");
        step.callId = DomainChecks.optionalText(callId, 80, "callId");
        step.name = DomainChecks.optionalText(name, 120, "name");
        step.startedAt = now;
        return step;
    }

    /**
     * Enter the approval-wait state (STARTED -> WAITING) while the bound
     * approval is pending (4.8.4 tool gateway). The same step is completed after
     * the approval retry executes.
     */
    public void waitForApproval(Instant now) {
        if (status != Status.STARTED) {
            throw new IllegalStateException("Step cannot wait for approval in status " + status);
        }
        this.status = Status.WAITING;
    }

    /** Bind the canonical call digest (tool + args + run + callId) once, for idempotent replay. */
    public void recordInputDigest(String digest) {
        if (inputDigest != null) {
            if (!inputDigest.equals(digest)) {
                throw new IllegalStateException("Step input digest is already bound to a different value");
            }
            return;
        }
        this.inputDigest = DomainChecks.requireHex64(digest, "inputDigest");
    }

    public void complete(
            Status finalStatus,
            String outputDigest,
            Map<String, Object> detail,
            String errorCode,
            Instant now
    ) {
        if (status != Status.STARTED && status != Status.WAITING) {
            throw new IllegalStateException("Step is already finished in status " + status);
        }
        if (finalStatus == Status.STARTED || finalStatus == Status.WAITING) {
            throw new IllegalArgumentException("Final step status must be terminal");
        }
        this.status = finalStatus;
        this.outputDigest = outputDigest == null ? null : DomainChecks.requireHex64(outputDigest, "outputDigest");
        this.detail = detail == null ? null : new LinkedHashMap<>(detail);
        this.errorCode = DomainChecks.optionalText(errorCode, 60, "errorCode");
        this.finishedAt = now;
        this.durationMs = (int) Math.max(0, now.toEpochMilli() - startedAt.toEpochMilli());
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

    public int getStepIndex() {
        return stepIndex;
    }

    public StepType getStepType() {
        return stepType;
    }

    public Status getStatus() {
        return status;
    }

    public UUID getToolId() {
        return toolId;
    }

    public String getToolCode() {
        return toolCode;
    }

    public String getCallId() {
        return callId;
    }

    public String getName() {
        return name;
    }

    public String getInputDigest() {
        return inputDigest;
    }

    public String getOutputDigest() {
        return outputDigest;
    }

    public Map<String, Object> getDetail() {
        return detail == null ? null : new LinkedHashMap<>(detail);
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Integer getDurationMs() {
        return durationMs;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
