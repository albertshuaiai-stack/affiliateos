package com.affiliateos.backend.ai.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Creation data for a Decision (review P0-04 16 fields + server fields).
 * Everything here is server-validated and server-classified: model output is
 * untrusted input that produced this proposal and is never written directly.
 */
public record AiDecisionDraft(
        UUID workspaceId,
        UUID agentId,
        UUID agentVersionId,
        UUID agentTaskId,
        UUID agentRunId,
        AiDecision.Origin origin,
        String objective,
        Map<String, Object> inputSnapshot,
        String analysisSummary,
        Map<String, Object> proposedAction,
        Map<String, Object> expectedImpact,
        RiskLevel riskLevel,
        OperationClass operationClass,
        BigDecimal confidence,
        AiDecision.ApprovalRequirement approvalRequirement,
        String actionPayloadDigest,
        String policyVersion,
        UUID actorUserId,
        String dedupeKey,
        Instant evaluationDueAt,
        String targetResourceType,
        UUID targetResourceId,
        UUID createdBy
) {
}
