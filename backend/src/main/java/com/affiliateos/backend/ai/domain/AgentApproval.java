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
 * Global approval form (P0-05 §3.2; stored in 4.8 agent_approvals).
 * One approval authorises exactly one successful execution: PENDING decides once,
 * APPROVED may be consumed once, expiry is checked at decision and execution time.
 * Default no self-approval: approver must differ from actor and requester.
 */
@Entity
@Table(name = "agent_approvals")
public class AgentApproval {

    public enum Status {
        PENDING, APPROVED, REJECTED, EXPIRED, CANCELLED, CONSUMED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "decision_id", updatable = false)
    private UUID decisionId;

    @Column(name = "action_request_id", length = 80, updatable = false)
    private String actionRequestId;

    @Column(name = "action_type", nullable = false, length = 80, updatable = false)
    private String actionType;

    @Column(name = "tool_code", length = 100, updatable = false)
    private String toolCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_class", nullable = false, length = 20, updatable = false)
    private OperationClass operationClass;

    @Column(name = "actor_user_id", nullable = false, updatable = false)
    private UUID actorUserId;

    @Column(name = "requested_by", updatable = false)
    private UUID requestedBy;

    @Column(name = "target_resource_type", nullable = false, length = 40, updatable = false)
    private String targetResourceType;

    @Column(name = "target_resource_id", updatable = false)
    private UUID targetResourceId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_scope", updatable = false)
    private Map<String, Object> targetScope;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_baseline", updatable = false)
    private Map<String, Object> targetBaseline;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    private Map<String, Object> payload;

    @Column(name = "payload_digest", nullable = false, length = 64, updatable = false)
    private String payloadDigest;

    @Column(name = "payload_schema_version", nullable = false, length = 20, updatable = false)
    private String payloadSchemaVersion;

    @Column(name = "budget_impact_amount", updatable = false)
    private BigDecimal budgetImpactAmount;

    @Column(name = "budget_impact_currency", length = 3, updatable = false)
    private String budgetImpactCurrency;

    @Column(name = "budget_impact_period", length = 20, updatable = false)
    private String budgetImpactPeriod;

    @Column(name = "policy_version", nullable = false, length = 20, updatable = false)
    private String policyVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 10, updatable = false)
    private RiskLevel riskLevel;

    @Column(name = "requires_approval", nullable = false, updatable = false)
    private boolean requiresApproval = true;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;

    @Column(name = "approver_user_id")
    private UUID approverUserId;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_comment", length = 500)
    private String decisionComment;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "consumed_execution_ref", length = 120)
    private String consumedExecutionRef;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "approval_preview", updatable = false)
    private Map<String, Object> approvalPreview;

    @Column(name = "step_id", updatable = false)
    private UUID stepId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AgentApproval() {
    }

    public static AgentApproval create(ApprovalDraft draft, Instant now) {
        if (draft.decisionId() == null && (draft.actionRequestId() == null || draft.actionRequestId().isBlank())) {
            throw new IllegalArgumentException("decisionId or actionRequestId is required");
        }
        AgentApproval approval = new AgentApproval();
        approval.workspaceId = DomainChecks.requireId(draft.workspaceId(), "workspaceId");
        approval.decisionId = draft.decisionId();
        approval.actionRequestId = DomainChecks.optionalText(draft.actionRequestId(), 80, "actionRequestId");
        approval.actionType = DomainChecks.requireText(draft.actionType(), 80, "actionType");
        approval.toolCode = DomainChecks.optionalText(draft.toolCode(), 100, "toolCode");
        approval.operationClass = Objects.requireNonNull(draft.operationClass(), "operationClass cannot be null");
        approval.actorUserId = DomainChecks.requireId(draft.actorUserId(), "actorUserId");
        approval.requestedBy = draft.requestedBy();
        approval.targetResourceType = DomainChecks.requireText(draft.targetResourceType(), 40, "targetResourceType");
        approval.targetResourceId = draft.targetResourceId();
        approval.targetScope = draft.targetScope() == null ? null : new LinkedHashMap<>(draft.targetScope());
        approval.targetBaseline = draft.targetBaseline() == null ? null : new LinkedHashMap<>(draft.targetBaseline());
        if (draft.payload() == null) {
            throw new IllegalArgumentException("payload cannot be null");
        }
        approval.payload = new LinkedHashMap<>(draft.payload());
        approval.payloadDigest = DomainChecks.requireHex64(draft.payloadDigest(), "payloadDigest");
        approval.payloadSchemaVersion = DomainChecks.requireText(draft.payloadSchemaVersion(), 20, "payloadSchemaVersion");
        approval.budgetImpactAmount = draft.budgetImpactAmount();
        if (draft.budgetImpactCurrency() != null
                && !draft.budgetImpactCurrency().matches("^[A-Z]{3}$")) {
            throw new IllegalArgumentException("budgetImpactCurrency must be an ISO-4217 code");
        }
        approval.budgetImpactCurrency = draft.budgetImpactCurrency();
        approval.budgetImpactPeriod = DomainChecks.optionalText(draft.budgetImpactPeriod(), 20, "budgetImpactPeriod");
        approval.policyVersion = DomainChecks.requireText(draft.policyVersion(), 20, "policyVersion");
        approval.riskLevel = Objects.requireNonNull(draft.riskLevel(), "riskLevel cannot be null");
        approval.requiresApproval = true;
        approval.status = Status.PENDING;
        approval.expiresAt = Objects.requireNonNull(draft.expiresAt(), "expiresAt cannot be null");
        if (!approval.expiresAt.isAfter(now)) {
            throw new IllegalArgumentException("expiresAt must be in the future");
        }
        approval.approvalPreview = draft.approvalPreview() == null ? null : new LinkedHashMap<>(draft.approvalPreview());
        approval.stepId = draft.stepId();
        approval.createdAt = now;
        approval.updatedAt = now;
        return approval;
    }

    public void approve(UUID approverUserId, String comment, Instant now) {
        requirePendingForDecision("approve", now);
        UUID approver = DomainChecks.requireId(approverUserId, "approverUserId");
        if (approver.equals(actorUserId) || approver.equals(requestedBy)) {
            throw new IllegalArgumentException("Self-approval is not allowed");
        }
        this.status = Status.APPROVED;
        this.approverUserId = approver;
        this.decidedAt = now;
        this.decisionComment = DomainChecks.optionalText(comment, 500, "decisionComment");
        this.updatedAt = now;
    }

    public void reject(UUID approverUserId, String comment, Instant now) {
        requirePendingForDecision("reject", now);
        this.status = Status.REJECTED;
        this.approverUserId = DomainChecks.requireId(approverUserId, "approverUserId");
        this.decidedAt = now;
        this.decisionComment = DomainChecks.optionalText(comment, 500, "decisionComment");
        this.updatedAt = now;
    }

    /** Lazy/sweeper expiry: PENDING or APPROVED past expiresAt becomes EXPIRED. */
    public void markExpired(Instant now) {
        if (status != Status.PENDING && status != Status.APPROVED) {
            throw new IllegalStateException("Approval cannot expire in status " + status);
        }
        if (expiresAt.isAfter(now)) {
            throw new IllegalStateException("Approval has not expired yet");
        }
        this.status = Status.EXPIRED;
        this.updatedAt = now;
    }

    public void cancel(Instant now) {
        if (status != Status.PENDING && status != Status.APPROVED) {
            throw new IllegalStateException("Approval cannot be cancelled in status " + status);
        }
        this.status = Status.CANCELLED;
        this.updatedAt = now;
    }

    /** One-time consumption on successful execution (C1/C6). */
    public void consume(String executionRef, Instant now) {
        if (status != Status.APPROVED) {
            throw new IllegalStateException("Only an APPROVED approval can be consumed, was " + status);
        }
        if (consumedAt != null) {
            throw new IllegalStateException("Approval was already consumed");
        }
        if (!expiresAt.isAfter(now)) {
            throw new IllegalStateException("Approval has expired");
        }
        this.consumedExecutionRef = DomainChecks.requireText(executionRef, 120, "executionRef");
        this.consumedAt = now;
        this.status = Status.CONSUMED;
        this.updatedAt = now;
    }

    public boolean isPending() {
        return status == Status.PENDING;
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    private void requirePendingForDecision(String action, Instant now) {
        if (status != Status.PENDING) {
            throw new IllegalStateException("Approval cannot " + action + " in status " + status);
        }
        if (!expiresAt.isAfter(now)) {
            throw new IllegalStateException("Approval has expired");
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

    public UUID getDecisionId() {
        return decisionId;
    }

    public String getActionRequestId() {
        return actionRequestId;
    }

    public String getActionType() {
        return actionType;
    }

    public String getToolCode() {
        return toolCode;
    }

    public OperationClass getOperationClass() {
        return operationClass;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public UUID getRequestedBy() {
        return requestedBy;
    }

    public String getTargetResourceType() {
        return targetResourceType;
    }

    public UUID getTargetResourceId() {
        return targetResourceId;
    }

    public Map<String, Object> getTargetScope() {
        return targetScope == null ? null : new LinkedHashMap<>(targetScope);
    }

    public Map<String, Object> getTargetBaseline() {
        return targetBaseline == null ? null : new LinkedHashMap<>(targetBaseline);
    }

    public Map<String, Object> getPayload() {
        return payload == null ? null : new LinkedHashMap<>(payload);
    }

    public String getPayloadDigest() {
        return payloadDigest;
    }

    public String getPayloadSchemaVersion() {
        return payloadSchemaVersion;
    }

    public BigDecimal getBudgetImpactAmount() {
        return budgetImpactAmount;
    }

    public String getBudgetImpactCurrency() {
        return budgetImpactCurrency;
    }

    public String getBudgetImpactPeriod() {
        return budgetImpactPeriod;
    }

    public String getPolicyVersion() {
        return policyVersion;
    }

    public RiskLevel getRiskLevel() {
        return riskLevel;
    }

    public boolean isRequiresApproval() {
        return requiresApproval;
    }

    public Status getStatus() {
        return status;
    }

    public UUID getApproverUserId() {
        return approverUserId;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public String getDecisionComment() {
        return decisionComment;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getConsumedAt() {
        return consumedAt;
    }

    public String getConsumedExecutionRef() {
        return consumedExecutionRef;
    }

    public Map<String, Object> getApprovalPreview() {
        return approvalPreview == null ? null : new LinkedHashMap<>(approvalPreview);
    }

    public UUID getStepId() {
        return stepId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
