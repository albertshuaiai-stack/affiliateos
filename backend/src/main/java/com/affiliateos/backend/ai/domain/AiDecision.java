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
import java.util.Objects;
import java.util.UUID;

/**
 * AI Decision (P0-04; owned by 4.8). Agent Run != Business Decision.
 *
 * Immutable after creation: inputSnapshot, analysisSummary, proposedAction,
 * expectedImpact, confidence, actionPayloadDigest, objective. Changes require a
 * new Decision (supersede).
 *
 * Lifecycle (global AI decision doc §3.4):
 * PROPOSED -> PENDING_APPROVAL -> APPROVED -> EXECUTING -> EXECUTED -> VERIFIED -> EVALUATED,
 * with REJECTED / EXPIRED / CANCELLED / EXECUTION_FAILED / VERIFY_FAILED / SUPERSEDED branches.
 */
@Entity
@Table(name = "ai_decisions")
public class AiDecision {

    public enum Origin {
        AI, HUMAN, SYSTEM
    }

    public enum ApprovalRequirement {
        NONE, REQUIRED
    }

    public enum ApprovalStatus {
        NOT_REQUIRED, PENDING, APPROVED, REJECTED, EXPIRED, CANCELLED
    }

    public enum ExecutionStatus {
        NOT_STARTED, EXECUTING, SUCCEEDED, FAILED, CANCELLED
    }

    public enum VerificationResult {
        VERIFIED, VERIFY_FAILED
    }

    public enum Status {
        PROPOSED, PENDING_APPROVAL, APPROVED, REJECTED, EXPIRED, CANCELLED,
        EXECUTING, EXECUTED, EXECUTION_FAILED, VERIFIED, VERIFY_FAILED, EVALUATED, SUPERSEDED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "agent_id", updatable = false)
    private UUID agentId;

    @Column(name = "agent_version_id", updatable = false)
    private UUID agentVersionId;

    @Column(name = "agent_task_id", updatable = false)
    private UUID agentTaskId;

    @Column(name = "agent_run_id", updatable = false)
    private UUID agentRunId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private Origin origin;

    @Column(nullable = false, length = 500, updatable = false)
    private String objective;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_snapshot", nullable = false, updatable = false)
    private Map<String, Object> inputSnapshot;

    @Column(name = "analysis_summary", updatable = false)
    private String analysisSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "proposed_action", nullable = false, updatable = false)
    private Map<String, Object> proposedAction;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "expected_impact", updatable = false)
    private Map<String, Object> expectedImpact;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 10, updatable = false)
    private RiskLevel riskLevel;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_class", nullable = false, length = 20, updatable = false)
    private OperationClass operationClass;

    @Column(updatable = false)
    private BigDecimal confidence;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_requirement", nullable = false, length = 20, updatable = false)
    private ApprovalRequirement approvalRequirement;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 20)
    private ApprovalStatus approvalStatus;

    @Column(name = "approval_id")
    private UUID approvalId;

    @Enumerated(EnumType.STRING)
    @Column(name = "execution_status", nullable = false, length = 20)
    private ExecutionStatus executionStatus = ExecutionStatus.NOT_STARTED;

    @Column(name = "execution_id")
    private UUID executionId;

    @Column(name = "execution_ref", length = 120)
    private String executionRef;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "execution_result")
    private Map<String, Object> executionResult;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_result", length = 20)
    private VerificationResult verificationResult;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "actual_performance")
    private Map<String, Object> actualPerformance;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evaluation_result")
    private Map<String, Object> evaluationResult;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;

    @Column(name = "action_payload_digest", nullable = false, length = 64, updatable = false)
    private String actionPayloadDigest;

    @Column(name = "policy_version", nullable = false, length = 20, updatable = false)
    private String policyVersion;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private UUID actorUserId;

    @Column(name = "dedupe_key", nullable = false, length = 64, updatable = false)
    private String dedupeKey;

    @Column(name = "superseded_by_decision_id")
    private UUID supersededByDecisionId;

    @Column(name = "evaluation_due_at")
    private Instant evaluationDueAt;

    @Column(name = "target_resource_type", length = 40, updatable = false)
    private String targetResourceType;

    @Column(name = "target_resource_id", updatable = false)
    private UUID targetResourceId;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AiDecision() {
    }

    public static AiDecision create(AiDecisionDraft draft, Instant now) {
        AiDecision decision = new AiDecision();
        decision.workspaceId = DomainChecks.requireId(draft.workspaceId(), "workspaceId");
        decision.origin = Objects.requireNonNull(draft.origin(), "origin cannot be null");
        decision.agentId = draft.agentId();
        decision.agentVersionId = draft.agentVersionId();
        decision.agentTaskId = draft.agentTaskId();
        decision.agentRunId = draft.agentRunId();
        if (decision.origin == Origin.AI
                && (decision.agentId == null || decision.agentVersionId == null
                || decision.agentTaskId == null || decision.agentRunId == null)) {
            throw new IllegalArgumentException("AI-origin decisions require agent/version/task/run");
        }
        decision.objective = DomainChecks.requireText(draft.objective(), 500, "objective");
        if (draft.inputSnapshot() == null) {
            throw new IllegalArgumentException("inputSnapshot cannot be null");
        }
        decision.inputSnapshot = new LinkedHashMap<>(draft.inputSnapshot());
        decision.analysisSummary = DomainChecks.optionalText(draft.analysisSummary(), 8000, "analysisSummary");
        if (draft.proposedAction() == null) {
            throw new IllegalArgumentException("proposedAction cannot be null");
        }
        decision.proposedAction = new LinkedHashMap<>(draft.proposedAction());
        decision.expectedImpact = draft.expectedImpact() == null ? null : new LinkedHashMap<>(draft.expectedImpact());
        decision.riskLevel = Objects.requireNonNull(draft.riskLevel(), "riskLevel cannot be null");
        decision.operationClass = Objects.requireNonNull(draft.operationClass(), "operationClass cannot be null");
        if (draft.confidence() != null
                && (draft.confidence().signum() < 0 || draft.confidence().compareTo(BigDecimal.ONE) > 0)) {
            throw new IllegalArgumentException("confidence must be between 0 and 1");
        }
        decision.confidence = draft.confidence();
        decision.approvalRequirement = Objects.requireNonNull(draft.approvalRequirement(), "approvalRequirement cannot be null");
        decision.approvalStatus = decision.approvalRequirement == ApprovalRequirement.NONE
                ? ApprovalStatus.NOT_REQUIRED
                : ApprovalStatus.PENDING;
        decision.executionStatus = ExecutionStatus.NOT_STARTED;
        decision.status = Status.PROPOSED;
        decision.actionPayloadDigest = DomainChecks.requireHex64(draft.actionPayloadDigest(), "actionPayloadDigest");
        decision.policyVersion = DomainChecks.requireText(draft.policyVersion(), 20, "policyVersion");
        decision.actorUserId = DomainChecks.requireId(draft.actorUserId(), "actorUserId");
        decision.dedupeKey = DomainChecks.requireHex64(draft.dedupeKey(), "dedupeKey");
        decision.evaluationDueAt = draft.evaluationDueAt();
        decision.targetResourceType = DomainChecks.optionalText(draft.targetResourceType(), 40, "targetResourceType");
        decision.targetResourceId = draft.targetResourceId();
        decision.createdBy = DomainChecks.requireId(draft.createdBy(), "createdBy");
        decision.createdAt = now;
        decision.updatedAt = now;
        return decision;
    }

    public void requireApproval(UUID approvalId, Instant now) {
        requireStatus(Status.PROPOSED, "request approval");
        if (approvalRequirement != ApprovalRequirement.REQUIRED) {
            throw new IllegalStateException("Decision does not require approval");
        }
        this.approvalId = DomainChecks.requireId(approvalId, "approvalId");
        this.approvalStatus = ApprovalStatus.PENDING;
        this.status = Status.PENDING_APPROVAL;
        this.updatedAt = now;
    }

    public void approve(Instant now) {
        if (status == Status.PENDING_APPROVAL) {
            this.approvalStatus = ApprovalStatus.APPROVED;
            this.status = Status.APPROVED;
        } else if (status == Status.PROPOSED && approvalRequirement == ApprovalRequirement.NONE) {
            this.status = Status.APPROVED;
        } else {
            throw new IllegalStateException("Decision cannot be approved in status " + status);
        }
        this.updatedAt = now;
    }

    public void reject(Instant now) {
        if (status != Status.PROPOSED && status != Status.PENDING_APPROVAL) {
            throw new IllegalStateException("Decision cannot be rejected in status " + status);
        }
        if (status == Status.PENDING_APPROVAL) {
            this.approvalStatus = ApprovalStatus.REJECTED;
        }
        this.status = Status.REJECTED;
        this.updatedAt = now;
    }

    public void expire(Instant now) {
        requireStatus(Status.PENDING_APPROVAL, "expire");
        this.approvalStatus = ApprovalStatus.EXPIRED;
        this.status = Status.EXPIRED;
        this.updatedAt = now;
    }

    public void cancel(Instant now) {
        if (status != Status.PROPOSED && status != Status.PENDING_APPROVAL && status != Status.APPROVED) {
            throw new IllegalStateException("Decision cannot be cancelled in status " + status);
        }
        if (status == Status.PENDING_APPROVAL || status == Status.APPROVED) {
            this.approvalStatus = ApprovalStatus.CANCELLED;
        }
        this.status = Status.CANCELLED;
        this.updatedAt = now;
    }

    /**
     * 4.8.7 Phase B record-level human acceptance: "accepted (record only)". Allowed
     * from PROPOSED only. It is NOT an execution authorization: no approval row is
     * created, approvalStatus is left untouched (it only reflects real approval
     * records), nothing is executed, and {@link #isExecutionAuthorized()} stays
     * false. Execution/verification/evaluation belong to Phase C and must be gated
     * by an actual approved approval record (not by status/approvalStatus alone).
     */
    public void recordAcceptance(Instant now) {
        if (status != Status.PROPOSED) {
            throw new IllegalStateException("Decision cannot be accepted in status " + status);
        }
        this.status = Status.APPROVED;
        this.updatedAt = now;
    }

    /** 4.8.7 Phase B record-level human rejection (from PROPOSED only; no approval row, nothing executed). */
    public void recordRejection(Instant now) {
        if (status != Status.PROPOSED) {
            throw new IllegalStateException("Decision cannot be rejected in status " + status);
        }
        this.status = Status.REJECTED;
        this.updatedAt = now;
    }

    /**
     * Information only (4.8.8): true only when a real approval record is bound
     * (approvalId set) and approved while the decision is APPROVED. Record-level
     * Phase B acceptance (no approvalId) is never execution-authorized. The Phase C
     * execution service must still validate the approval row itself (APPROVED, not
     * expired, not consumed, digest bound) plus the 6 pre-execution checks; it must
     * never authorize execution from status/approvalStatus alone.
     */
    public boolean isExecutionAuthorized() {
        return approvalId != null
                && approvalStatus == ApprovalStatus.APPROVED
                && status == Status.APPROVED;
    }

    /** True when the current APPROVED/REJECTED status came from a record-level (no approval record) decision. */
    public boolean isRecordOnlyAcceptance() {
        return approvalId == null && (status == Status.APPROVED || status == Status.REJECTED);
    }

    public void startExecution(Instant now) {
        requireStatus(Status.APPROVED, "start execution");
        this.status = Status.EXECUTING;
        this.executionStatus = ExecutionStatus.EXECUTING;
        this.updatedAt = now;
    }

    public void retryExecution(Instant now) {
        requireStatus(Status.EXECUTION_FAILED, "retry execution");
        this.status = Status.EXECUTING;
        this.executionStatus = ExecutionStatus.EXECUTING;
        this.updatedAt = now;
    }

    public void markExecuted(String executionRef, Map<String, Object> result, Instant now) {
        requireStatus(Status.EXECUTING, "record execution success");
        this.executionRef = DomainChecks.requireText(executionRef, 120, "executionRef");
        this.executionResult = result == null ? null : new LinkedHashMap<>(result);
        this.executionStatus = ExecutionStatus.SUCCEEDED;
        this.status = Status.EXECUTED;
        this.updatedAt = now;
    }

    public void markExecutionFailed(Map<String, Object> result, Instant now) {
        requireStatus(Status.EXECUTING, "record execution failure");
        this.executionResult = result == null ? null : new LinkedHashMap<>(result);
        this.executionStatus = ExecutionStatus.FAILED;
        this.status = Status.EXECUTION_FAILED;
        this.updatedAt = now;
    }

    public void markVerified(Instant now) {
        requireStatus(Status.EXECUTED, "verify");
        this.verificationResult = VerificationResult.VERIFIED;
        this.verifiedAt = now;
        this.status = Status.VERIFIED;
        this.updatedAt = now;
    }

    public void markVerifyFailed(Instant now) {
        requireStatus(Status.EXECUTED, "fail verification");
        this.verificationResult = VerificationResult.VERIFY_FAILED;
        this.verifiedAt = now;
        this.status = Status.VERIFY_FAILED;
        this.updatedAt = now;
    }

    public void markEvaluated(
            Map<String, Object> evaluationResult,
            Map<String, Object> actualPerformance,
            Instant now
    ) {
        requireStatus(Status.VERIFIED, "evaluate");
        if (evaluationResult == null || actualPerformance == null) {
            throw new IllegalArgumentException("evaluationResult and actualPerformance are required");
        }
        this.evaluationResult = new LinkedHashMap<>(evaluationResult);
        this.actualPerformance = new LinkedHashMap<>(actualPerformance);
        this.status = Status.EVALUATED;
        this.updatedAt = now;
    }

    /** Replace an un-executed decision with a newer decision (same workspace enforced by composite FK). */
    public void supersede(UUID newDecisionId, Instant now) {
        if (status != Status.PROPOSED && status != Status.PENDING_APPROVAL && status != Status.APPROVED) {
            throw new IllegalStateException("Only an un-executed decision can be superseded, was " + status);
        }
        this.supersededByDecisionId = DomainChecks.requireId(newDecisionId, "supersededByDecisionId");
        this.status = Status.SUPERSEDED;
        this.updatedAt = now;
    }

    private void requireStatus(Status expected, String action) {
        if (status != expected) {
            throw new IllegalStateException("Decision cannot " + action + " in status " + status);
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

    public UUID getAgentId() {
        return agentId;
    }

    public UUID getAgentVersionId() {
        return agentVersionId;
    }

    public UUID getAgentTaskId() {
        return agentTaskId;
    }

    public UUID getAgentRunId() {
        return agentRunId;
    }

    public Origin getOrigin() {
        return origin;
    }

    public String getObjective() {
        return objective;
    }

    public Map<String, Object> getInputSnapshot() {
        return inputSnapshot == null ? null : new LinkedHashMap<>(inputSnapshot);
    }

    public String getAnalysisSummary() {
        return analysisSummary;
    }

    public Map<String, Object> getProposedAction() {
        return proposedAction == null ? null : new LinkedHashMap<>(proposedAction);
    }

    public Map<String, Object> getExpectedImpact() {
        return expectedImpact == null ? null : new LinkedHashMap<>(expectedImpact);
    }

    public RiskLevel getRiskLevel() {
        return riskLevel;
    }

    public OperationClass getOperationClass() {
        return operationClass;
    }

    public BigDecimal getConfidence() {
        return confidence;
    }

    public ApprovalRequirement getApprovalRequirement() {
        return approvalRequirement;
    }

    public ApprovalStatus getApprovalStatus() {
        return approvalStatus;
    }

    public UUID getApprovalId() {
        return approvalId;
    }

    public ExecutionStatus getExecutionStatus() {
        return executionStatus;
    }

    public UUID getExecutionId() {
        return executionId;
    }

    public String getExecutionRef() {
        return executionRef;
    }

    public Map<String, Object> getExecutionResult() {
        return executionResult == null ? null : new LinkedHashMap<>(executionResult);
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }

    public VerificationResult getVerificationResult() {
        return verificationResult;
    }

    public Map<String, Object> getActualPerformance() {
        return actualPerformance == null ? null : new LinkedHashMap<>(actualPerformance);
    }

    public Map<String, Object> getEvaluationResult() {
        return evaluationResult == null ? null : new LinkedHashMap<>(evaluationResult);
    }

    public Status getStatus() {
        return status;
    }

    public String getActionPayloadDigest() {
        return actionPayloadDigest;
    }

    public String getPolicyVersion() {
        return policyVersion;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public String getDedupeKey() {
        return dedupeKey;
    }

    public UUID getSupersededByDecisionId() {
        return supersededByDecisionId;
    }

    public Instant getEvaluationDueAt() {
        return evaluationDueAt;
    }

    public String getTargetResourceType() {
        return targetResourceType;
    }

    public UUID getTargetResourceId() {
        return targetResourceId;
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
