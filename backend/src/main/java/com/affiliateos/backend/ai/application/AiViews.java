package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.domain.Agent;
import com.affiliateos.backend.ai.domain.AgentApproval;
import com.affiliateos.backend.ai.domain.AgentRun;
import com.affiliateos.backend.ai.domain.AgentRunStep;
import com.affiliateos.backend.ai.domain.AgentTask;
import com.affiliateos.backend.ai.domain.AgentTool;
import com.affiliateos.backend.ai.domain.AgentVersion;
import com.affiliateos.backend.ai.domain.AiDecision;
import com.affiliateos.backend.ai.domain.AiDecisionEvent;
import com.affiliateos.backend.ai.domain.PromptVersion;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read models exposed by the 4.8 control-plane API (list responses omit prompt/input/result bodies). */
public final class AiViews {

    private AiViews() {
    }

    public record AgentSummary(
            UUID id,
            String code,
            String name,
            String description,
            String status,
            Integer currentPublishedVersion,
            UUID createdBy,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static AgentSummary from(Agent agent, Integer currentPublishedVersion) {
            return new AgentSummary(
                    agent.getId(), agent.getCode(), agent.getName(), agent.getDescription(),
                    agent.getStatus().name(), currentPublishedVersion, agent.getCreatedBy(),
                    agent.getCreatedAt(), agent.getUpdatedAt());
        }
    }

    public record VersionSummary(
            UUID id,
            UUID agentId,
            int version,
            String status,
            UUID promptVersionId,
            String model,
            int timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            Instant publishedAt,
            Instant createdAt
    ) {
        public static VersionSummary from(AgentVersion version) {
            return new VersionSummary(
                    version.getId(), version.getAgentId(), version.getVersion(), version.getStatus().name(),
                    version.getPromptVersionId(), version.getModel(), version.getTimeoutSeconds(),
                    version.getMaxTokens(), version.getMaxCost(), version.getPublishedAt(), version.getCreatedAt());
        }
    }

    public record AgentDetail(AgentSummary agent, List<VersionSummary> versions) {
    }

    public record VersionDetail(
            VersionSummary version,
            Map<String, Object> modelParams,
            Map<String, Object> inputSchema,
            Map<String, Object> outputSchema,
            List<String> toolCodes,
            UUID publishedBy
    ) {
    }

    public record PromptView(
            UUID id,
            UUID workspaceId,
            String code,
            int version,
            String name,
            List<Map<String, Object>> variables,
            String contentHash,
            String status,
            Instant createdAt,
            Instant publishedAt
    ) {
        /** List view: never includes the template content. */
        public static PromptView from(PromptVersion prompt) {
            return new PromptView(
                    prompt.getId(), prompt.getWorkspaceId(), prompt.getCode(), prompt.getVersion(),
                    prompt.getName(), prompt.getVariables(), prompt.getContentHash(), prompt.getStatus().name(),
                    prompt.getCreatedAt(), prompt.getPublishedAt());
        }
    }

    public record PromptDetail(
            PromptView prompt,
            String content,
            UUID createdBy,
            UUID publishedBy
    ) {
    }

    /** Tool directory view; handler_key is internal and never exposed. */
    public record ToolView(
            UUID id,
            String code,
            String name,
            String description,
            String riskLevel,
            String sideEffect,
            boolean requiresApproval,
            String status
    ) {
        public static ToolView from(AgentTool tool) {
            return new ToolView(
                    tool.getId(), tool.getCode(), tool.getName(), tool.getDescription(),
                    tool.getRiskLevel().name(), tool.getSideEffect().name(), tool.isRequiresApproval(),
                    tool.getStatus().name());
        }
    }

    /** Task list/control view: never includes input/context bodies. */
    public record TaskView(
            UUID id,
            UUID agentId,
            UUID agentVersionId,
            String title,
            String status,
            int priority,
            UUID requestedBy,
            String triggerSource,
            Integer timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            String failureCode,
            UUID finalRunId,
            Instant startedAt,
            Instant finishedAt,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static TaskView from(AgentTask task) {
            return new TaskView(
                    task.getId(), task.getAgentId(), task.getAgentVersionId(), task.getTitle(),
                    task.getStatus().name(), task.getPriority(), task.getRequestedBy(),
                    task.getTriggerSource().name(), task.getTimeoutSeconds(), task.getMaxTokens(),
                    task.getMaxCost(), task.getFailureCode(), task.getFinalRunId(), task.getStartedAt(),
                    task.getFinishedAt(), task.getCreatedAt(), task.getUpdatedAt());
        }
    }

    public record RunView(
            UUID id,
            UUID taskId,
            int attempt,
            String status,
            UUID agentVersionId,
            UUID promptVersionId,
            String model,
            Map<String, Object> result,
            String errorCode,
            String errorMessage,
            int tokensInput,
            int tokensOutput,
            int tokensTotal,
            BigDecimal costAmount,
            String costCurrency,
            int toolCallCount,
            int approvalCount,
            int decisionCount,
            Instant startedAt,
            Instant finishedAt,
            Instant heartbeatAt,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static RunView from(AgentRun run) {
            return new RunView(
                    run.getId(), run.getTaskId(), run.getAttempt(), run.getStatus().name(),
                    run.getAgentVersionId(), run.getPromptVersionId(), run.getModel(), run.getResult(),
                    run.getErrorCode(), run.getErrorMessage(), run.getTokensInput(), run.getTokensOutput(),
                    run.getTokensTotal(), run.getCostAmount(), run.getCostCurrency(), run.getToolCallCount(),
                    run.getApprovalCount(), run.getDecisionCount(), run.getStartedAt(), run.getFinishedAt(),
                    run.getHeartbeatAt(), run.getCreatedAt(), run.getUpdatedAt());
        }
    }

    public record StepView(
            UUID id,
            int stepIndex,
            String stepType,
            String status,
            UUID toolId,
            String toolCode,
            String callId,
            String name,
            String inputDigest,
            String outputDigest,
            Map<String, Object> detail,
            Instant startedAt,
            Instant finishedAt,
            Integer durationMs,
            String errorCode
    ) {
        public static StepView from(AgentRunStep step) {
            return new StepView(
                    step.getId(), step.getStepIndex(), step.getStepType().name(), step.getStatus().name(),
                    step.getToolId(), step.getToolCode(), step.getCallId(), step.getName(),
                    step.getInputDigest(), step.getOutputDigest(), step.getDetail(), step.getStartedAt(),
                    step.getFinishedAt(), step.getDurationMs(), step.getErrorCode());
        }
    }

    public record TaskDetail(
            TaskView task,
            Map<String, Object> input,
            Map<String, Object> context,
            RunView latestRun,
            List<RunView> runs
    ) {
    }

    /** Approval view; the raw payload is not exposed (preview only), matching the approval API design. */
    public record ApprovalView(
            UUID id,
            UUID decisionId,
            String actionRequestId,
            String actionType,
            String toolCode,
            String operationClass,
            UUID actorUserId,
            UUID requestedBy,
            String targetResourceType,
            UUID targetResourceId,
            Map<String, Object> targetScope,
            String payloadDigest,
            String payloadSchemaVersion,
            BigDecimal budgetImpactAmount,
            String budgetImpactCurrency,
            String budgetImpactPeriod,
            String policyVersion,
            String riskLevel,
            boolean requiresApproval,
            String status,
            UUID approverUserId,
            Instant decidedAt,
            String decisionComment,
            Instant expiresAt,
            Instant consumedAt,
            String consumedExecutionRef,
            Map<String, Object> approvalPreview,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static ApprovalView from(AgentApproval approval) {
            return new ApprovalView(
                    approval.getId(), approval.getDecisionId(), approval.getActionRequestId(),
                    approval.getActionType(), approval.getToolCode(), approval.getOperationClass().name(),
                    approval.getActorUserId(), approval.getRequestedBy(), approval.getTargetResourceType(),
                    approval.getTargetResourceId(), approval.getTargetScope(), approval.getPayloadDigest(),
                    approval.getPayloadSchemaVersion(), approval.getBudgetImpactAmount(),
                    approval.getBudgetImpactCurrency(), approval.getBudgetImpactPeriod(), approval.getPolicyVersion(),
                    approval.getRiskLevel().name(), approval.isRequiresApproval(), approval.getStatus().name(),
                    approval.getApproverUserId(), approval.getDecidedAt(), approval.getDecisionComment(),
                    approval.getExpiresAt(), approval.getConsumedAt(), approval.getConsumedExecutionRef(),
                    approval.getApprovalPreview(), approval.getCreatedAt(), approval.getUpdatedAt());
        }
    }

    public record UsageItem(
            String provider,
            String model,
            String currency,
            long promptTokens,
            long completionTokens,
            long totalTokens,
            long cachedInputTokens,
            long reasoningTokens,
            BigDecimal costAmount,
            long calls
    ) {
    }

    public record UsageReport(Instant from, Instant to, List<UsageItem> items) {
    }

    public record TaskCreated(TaskView task, boolean created) {
    }

    // ------------------------------------------------------------- decisions (4.8.7)

    /**
     * Decision list/summary view (Decision domain: ai:approve only). Deliberately
     * omits analysisSummary / expectedImpact / proposedAction / executionResult /
     * actualPerformance / evaluationResult (detail only, design §5.4).
     */
    public record DecisionSummary(
            UUID id,
            UUID agentTaskId,
            UUID agentRunId,
            UUID agentId,
            UUID agentVersionId,
            String origin,
            String objective,
            String actionType,
            String operationClass,
            String riskLevel,
            String approvalRequirement,
            String approvalStatus,
            String executionStatus,
            String status,
            String policyVersion,
            String targetResourceType,
            UUID targetResourceId,
            BigDecimal confidence,
            boolean executionAuthorized,
            boolean recordOnlyAcceptance,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static DecisionSummary from(AiDecision decision) {
            return new DecisionSummary(
                    decision.getId(), decision.getAgentTaskId(), decision.getAgentRunId(),
                    decision.getAgentId(), decision.getAgentVersionId(), decision.getOrigin().name(),
                    decision.getObjective(), actionTypeOf(decision),
                    decision.getOperationClass().name(), decision.getRiskLevel().name(),
                    decision.getApprovalRequirement().name(), decision.getApprovalStatus().name(),
                    decision.getExecutionStatus().name(), decision.getStatus().name(),
                    decision.getPolicyVersion(), decision.getTargetResourceType(),
                    decision.getTargetResourceId(), decision.getConfidence(),
                    decision.isExecutionAuthorized(), decision.isRecordOnlyAcceptance(),
                    decision.getCreatedAt(), decision.getUpdatedAt());
        }
    }

    /** Decision detail view (ai:approve only; all read models are redacted server-side data). */
    public record DecisionDetail(
            DecisionSummary summary,
            Map<String, Object> inputSnapshot,
            String analysisSummary,
            Map<String, Object> proposedAction,
            Map<String, Object> expectedImpact,
            Map<String, Object> budgetImpact,
            String actionPayloadDigest,
            String policyVersion,
            UUID approvalId,
            UUID actorUserId,
            UUID createdBy,
            String executionRef,
            Map<String, Object> executionResult,
            Instant verifiedAt,
            String verificationResult,
            Map<String, Object> actualPerformance,
            Map<String, Object> evaluationResult,
            UUID supersededByDecisionId,
            Instant evaluationDueAt
    ) {
        public static DecisionDetail from(AiDecision decision) {
            Object budget = decision.getProposedAction() == null ? null
                    : decision.getProposedAction().get("budget_impact");
            return new DecisionDetail(
                    DecisionSummary.from(decision), decision.getInputSnapshot(), decision.getAnalysisSummary(),
                    decision.getProposedAction(), decision.getExpectedImpact(),
                    budget instanceof Map<?, ?> map ? castMap(map) : null,
                    decision.getActionPayloadDigest(), decision.getPolicyVersion(),
                    decision.getApprovalId(), decision.getActorUserId(), decision.getCreatedBy(),
                    decision.getExecutionRef(), decision.getExecutionResult(), decision.getVerifiedAt(),
                    decision.getVerificationResult() == null ? null : decision.getVerificationResult().name(),
                    decision.getActualPerformance(), decision.getEvaluationResult(),
                    decision.getSupersededByDecisionId(), decision.getEvaluationDueAt());
        }
    }

    public record DecisionEventView(
            UUID id,
            String eventType,
            String fromStatus,
            String toStatus,
            String actorType,
            UUID actorId,
            Map<String, Object> detail,
            Instant createdAt
    ) {
        public static DecisionEventView from(AiDecisionEvent event) {
            return new DecisionEventView(
                    event.getId(), event.getEventType().name(), event.getFromStatus(), event.getToStatus(),
                    event.getActorType().name(), event.getActorId(), event.getDetail(), event.getCreatedAt());
        }
    }

    private static String actionTypeOf(AiDecision decision) {
        Map<String, Object> proposedAction = decision.getProposedAction();
        if (proposedAction == null) {
            return null;
        }
        Object value = proposedAction.get("action_type");
        return value == null ? null : value.toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }
}
